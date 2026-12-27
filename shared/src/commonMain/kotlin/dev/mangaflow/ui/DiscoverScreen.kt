package dev.mangaflow.ui

import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import dev.mangaflow.data.FederatedSearchSource
import dev.mangaflow.experience.sourceNetwork

import dev.mangaflow.typography.MangaFontScene

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

import androidx.compose.material.icons.outlined.ViewList

import androidx.compose.foundation.layout.asPaddingValues

import dev.mangaflow.ui.platform.*

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Female
import androidx.compose.material.icons.outlined.Male
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.StarOutline
import dev.mangaflow.ui.motion.MotionButton as Button
import dev.mangaflow.ui.motion.MotionBusyIndicator as CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import dev.mangaflow.ui.motion.MotionTextButton as TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import dev.mangaflow.platform.LocalMangaContext as LocalContext
import dev.mangaflow.platform.*
import dev.mangaflow.platform.storage.applicationContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.size.Scale as DecodeScale
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.mangaflow.BrowseState
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.data.UnifiedMangaRepository
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.data.DiscoveryMode
import dev.mangaflow.data.RankPeriod
import dev.mangaflow.data.RankAudience
import dev.mangaflow.storage.ReadingProgress
import androidx.compose.material.icons.outlined.History
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.data.MangaTag
import dev.mangaflow.data.SearchTarget
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.BottomPullLoadIndicator
import dev.mangaflow.ui.motion.bottomPullLoad
import dev.mangaflow.ui.motion.rememberBottomPullLoadState
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.desktopGlyphMotion
import dev.mangaflow.ui.motion.GlyphMotion
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.chrisbanes.haze.HazeState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.sin

/** A title, alias or merged source alone cannot identify a chapter to resume. */
internal fun List<ReadingProgress>.latestDiscoveryReading(work: Manga): ReadingProgress? =
    asSequence().filter { it.manga.id == work.id && it.manga.sourceId == work.sourceId && it.chapterId.isNotBlank() }
        .maxByOrNull(ReadingProgress::updatedAt)

private fun List<ReadingProgress>.discoveryProgressIndex(
    eligible: Set<String>? = null,
): Map<Pair<String, String>, ReadingProgress> {
    val indexed = mutableMapOf<Pair<String, String>, ReadingProgress>()
    for (record in this) {
        if (record.chapterId.isBlank() || eligible != null && record.manga.sourceId !in eligible) continue
        val key = record.manga.sourceId to record.manga.id
        val before = indexed[key]
        if (before == null || record.updatedAt > before.updatedAt) indexed[key] = record
    }
    return indexed
}

/** Only an existing exact source record can resume; visual grouping is not a chapter association. */
internal fun searchResumeRecord(
    representative: Manga, direct: List<Manga>, history: Map<Pair<String, String>, ReadingProgress>,
): ReadingProgress? {
    history[representative.sourceId to representative.id]?.let { return it }
    var found: ReadingProgress? = null
    for (work in direct) {
        val candidate = history[work.sourceId to work.id] ?: continue
        // A duplicate source row points at the same map entry. Two distinct histories are ambiguous.
        if (found != null && found !== candidate) return null
        found = candidate
    }
    return found
}

private data class SearchReadingShortcut(val resultId: String, val record: ReadingProgress)

private class SearchReadingIndex(search: BrowseState, history: Map<Pair<String, String>, ReadingProgress>) {
    val records = mutableMapOf<String, ReadingProgress>()
    val shortcuts: List<SearchReadingShortcut>

    init {
        val buried = mutableListOf<SearchReadingShortcut>()
        val unique = mutableSetOf<Pair<String, String>>()
        val federated = search.isFederatedSearch
        for ((index, manga) in search.items.withIndex()) {
            val direct = if (federated) search.sourceMatches[manga.id].orEmpty() else emptyList()
            val record = searchResumeRecord(manga, direct, history) ?: continue
            records[manga.id] = record
            // The first two rows already expose a direct action. A merged result should
            // not create another shortcut for the very same reading record.
            if (unique.add(record.manga.sourceId to record.manga.id) && index >= 2)
                buried.add(SearchReadingShortcut(manga.id, record))
        }
        shortcuts = buried.apply { sortByDescending { it.record.updatedAt } }
    }
}

@Composable
private fun LocalSearchHistory(
    query: String, history: Map<Pair<String, String>, ReadingProgress>, repository: MangaRepository,
    active: Boolean, onRead: (ReadingProgress) -> Unit,
) {
    val term = remember(query) { compactReadingName(normalizeNfkc(query).lowercase().trim()) }
    if (term.length !in 2..64 || !term.any(Char::isLetter)) return
    val state = remember(term, history) { mutableStateOf<Pair<Boolean, List<SearchReadingShortcut>>?>(null) }
    LaunchedEffect(state) {
        state.value = withContext(Dispatchers.Default) {
            val (exact, ranked) = rankedReadingHistory(term, history.values)
            exact to ranked.map { SearchReadingShortcut(it.manga.id, it) }
        }
    }
    val (direct, books) = state.value ?: return
    if (books.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Text(if (direct) "本机读过的同名作品" else "本机读过的相关作品",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SearchReadingChooser(books, repository, active) { _, record -> onRead(record) }
    }
}

@Composable
private fun SearchReadingChooser(
    candidates: List<SearchReadingShortcut>, repository: MangaRepository, active: Boolean,
    onRead: (String, ReadingProgress) -> Unit,
) {
    var selected by remember { mutableStateOf<Pair<String, String>?>(null) }
    val position = remember(candidates, selected) {
        val identity = selected
        if (identity == null) 0 else candidates.indexOfFirst {
            it.record.manga.sourceId == identity.first && it.record.manga.id == identity.second
        }.coerceAtLeast(0)
    }
    val item = candidates[position]
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.weight(1f)) {
            key(item.resultId, item.record) {
                SearchReadingStrip(item.record, repository, active, compact = candidates.size > 1) {
                    onRead(item.resultId, item.record)
                }
            }
        }
        if (candidates.size > 1) {
            val next = candidates[(position + 1) % candidates.size]
            val nextBook = next.record.manga
            val label = "切换续读作品，下一部${nextBook.title}"
            MotionIconButton(onClick = { selected = nextBook.sourceId to nextBook.id }, enabled = active,
                modifier = Modifier.size(52.dp).semantics { stateDescription = "第 ${position + 1} 部，共 ${candidates.size} 部" },
                tooltip = label) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, label, Modifier.size(17.dp))
                    Text(mangaNumberText("${position + 1}/${candidates.size}"), style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun SearchReadingStrip(record: ReadingProgress, repository: MangaRepository,
    active: Boolean, compact: Boolean, onRead: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val source = record.manga.sourceName.ifBlank { sourceDisplayName(record.manga.sourceId) }
    val caption = if (repository is UnifiedMangaRepository)
        copyShelfChapterCaption(repository.copy, record.manga, record.chapterId, record.chapterTitle)
    else record.chapterTitle
    val location = recentReadingLocation(record, caption)
    val interaction = remember { MutableInteractionSource() }
    val label = "续读${record.manga.title}，$source，$location"
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp))
        .background(colors.secondaryContainer)
        .clickable(interactionSource = interaction, indication = null, enabled = active, role = Role.Button,
            onClickLabel = label, onClick = onRead)
        .motionPress(interaction, pressedScale = .99f)
        .heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!compact) MangaCover(record.manga, repository,
            Modifier.size(36.dp, 50.dp).mangaCoverCard(5.dp, shadowRadius = 2.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(record.manga.title, style = browseTitleStyle(16.sp, 21.sp), color = colors.onSecondaryContainer,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(mangaNumberText(listOf(source, location).filter(String::isNotBlank).joinToString(" · ")),
                style = MaterialTheme.typography.bodySmall, color = colors.onSecondaryContainer,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val page = detailReadingPage(record)
        Text(if (page == null || compact) "续读" else "续读 · 第 ${page} 页", color = colors.onSecondaryContainer,
            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!compact) Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp), tint = colors.onSecondaryContainer)
    }
}

/** Native feeds/options belong to UI identity; non-search BrowseState keys omit their source scope. */
private fun browseContentKey(state: BrowseState): String =
    if (state.sourceScope.startsWith("scoped:"))
        "browse:${state.sourceScope.length}:${state.sourceScope}:${state.cacheKey}"
    else state.cacheKey

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(
    state: BrowseState,
    backgroundState: BrowseState,
    searchExpanded: Boolean,
    searchBackdrop: HazeState,
    wallpaper: @Composable () -> Unit = {},
    backgroundInParent: Boolean = false,
    contentTopPadding: Dp,
    canAutoAdvance: Boolean,
    repository: MangaRepository,
    discoverColumns: Int = 3,
    updateColumns: Int = 3,
    onDiscoverColumnsChange: (Int) -> Unit,
    onUpdateColumnsChange: (Int) -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onMore: () -> Unit,
    onOpen: (Manga) -> Unit,
    isFavorite: (Manga) -> Boolean,
    onToggleFavorite: (Manga) -> Unit,
    onManageSources: (() -> Unit)? = null,
    onExplore: (() -> Unit)? = null,
    sourceControls: (@Composable (active: Boolean, onPresenceChange: (Boolean) -> Unit) -> Unit)? = null,
    onRetrySourceFilters: (() -> Unit)? = null,
    adultProfile: Boolean = false,
    active: Boolean = true,
    prepareNextPage: (suspend (BrowseState) -> Unit)? = null,
    onReconnect: ((Long) -> Unit)? = null,
    onArtworkVisibility: (Boolean) -> Unit = {},
    history: List<ReadingProgress> = emptyList(),
    favorites: List<Manga> = emptyList(),
    onContinue: ((ReadingProgress) -> Unit)? = null,
    onChapterHistory: ((ReadingProgress) -> Unit)? = null,
) {
    val reportArtwork by rememberUpdatedState(onArtworkVisibility)
    DisposableEffect(Unit) { onDispose { reportArtwork(false) } }
    val browse = if (!state.isSearch) state else backgroundState
    val browseKey = browseContentKey(browse)
    val featuredIds = rememberFeaturedIds(browse, adultProfile)
    val positions = if (adultProfile) remember { LinkedHashMap<String, MangaBrowsePosition>() }
        else rememberSaveable(saver = BrowsePositionsSaver) { LinkedHashMap() }
    var actionsManga by remember { mutableStateOf<Manga?>(null) }
    var ratingsManga by remember { mutableStateOf<Manga?>(null) }
    val sourceFan = remember { MetricSourceFanState() }
    var sourceToolsOwner by remember { mutableStateOf<String?>(null) }
    val coverTransition = LocalMangaCoverTransition.current
    LaunchedEffect(active, searchExpanded) {
        if (!active || searchExpanded) { actionsManga = null; ratingsManga = null; sourceFan.clear() }
    }
    LaunchedEffect(browseKey) { sourceFan.clear() }
    val unobscured = active && !searchExpanded && actionsManga == null && ratingsManga == null &&
        sourceFan.request == null && sourceToolsOwner != browseKey
    val desktopActions: (Manga) -> List<DesktopMenuAction> = { manga ->
        listOfNotNull(
            DesktopMenuAction("查看详情", icon = Icons.Outlined.Info) {
                coverTransition?.select?.invoke(null)
                onOpen(manga)
            },
            desktopShelfAction(isFavorite(manga)) { onToggleFavorite(manga) },
            if (adultProfile) null else DesktopMenuAction("各站评分", icon = Icons.Outlined.StarOutline) { ratingsManga = manga },
        )
    }
    CompositionLocalProvider(LocalMetricSourceFan provides sourceFan) {
    Box(Modifier.fillMaxSize().mangaHazeSource(searchBackdrop)
        .background(if (backgroundInParent) Color.Transparent else MaterialTheme.colorScheme.background)
        .motionInputGate(active && !searchExpanded)) {
        // Wallpaper and scroll content are one captured scene. The header remains a foreground sibling.
        wallpaper()
        MotionTabContent(
            selected = browse,
            modifier = Modifier.fillMaxSize(),
            // Selection owns one entrance. Cache hydration and network results
            // update that same pane instead of entering it a second time.
            contentKey = ::browseContentKey,
            order = { it.mode.ordinal * 8 + it.period.ordinal * 2 + it.audience.ordinal },
            soft = true,
        ) { pane ->
            val paneKey = browseContentKey(pane)
            val selectedPane = paneKey == browseKey
            var exitTopPadding by remember(paneKey) { mutableStateOf(contentTopPadding) }
            SideEffect { if (selectedPane) exitTopPadding = contentTopPadding }
            val sourceHeader: (@Composable () -> Unit)? = if (sourceControls == null) null else ({
                sourceControls(active && !searchExpanded && selectedPane) { present ->
                    if (present && selectedPane) sourceToolsOwner = paneKey
                    else if (!present && sourceToolsOwner == paneKey) sourceToolsOwner = null
                }
            })
            // Header clearance travels with the list; neither source controls nor
            // the outgoing ranking's last offset constrain the scroll viewport.
            val visible = unobscured && selectedPane && !adultProfile
            CompositionLocalProvider(LocalMangaMetricsVisible provides visible, LocalBrowseWarmupEnabled provides visible) {
                DiscoveryPane(pane, positions, repository,
                    featuredIds = featuredIds,
                    favorites = favorites,
                    history = history, onContinue = onContinue, onChapterHistory = onChapterHistory, isFavorite = isFavorite,
                    columns = (if (pane.mode == DiscoveryMode.LATEST) updateColumns else discoverColumns).let {
                        if (platformKind == PlatformKind.DESKTOP) it.coerceIn(0, 8) else it.coerceIn(1, 4)
                    },
                    onColumnsChange = if (pane.mode == DiscoveryMode.LATEST) onUpdateColumnsChange else onDiscoverColumnsChange,
                    backdrop = searchBackdrop,
                    active = unobscured && selectedPane,
                    canAutoAdvance = canAutoAdvance,
                    onRefresh = onRefresh, onRetry = onRetry, onMore = onMore, onOpen = onOpen,
                    prepareNextPage = prepareNextPage, onReconnect = onReconnect,
                    onManageSources = onManageSources, onExplore = onExplore,
                    sourceHeader = sourceHeader, onRetrySourceFilters = onRetrySourceFilters.takeIf { selectedPane },
                    adultProfile = adultProfile,
                    onManage = { actionsManga = it }, onRatings = { ratingsManga = it },
                    desktopActions = desktopActions,
                    onArtworkVisibility = { shown -> if (selectedPane) reportArtwork(shown) },
                    topPadding = if (selectedPane) contentTopPadding else exitTopPadding)
            }
        }
    }
    }
    MetricSourceFan(sourceFan, backdrop = searchBackdrop)
    actionsManga?.let { manga ->
        MotionBottomSheet(onDismissRequest = { actionsManga = null }, desktopCloseButton = true, desktopWidth = 440.dp) { dismiss ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
                Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    MangaCover(manga, repository, Modifier.width(48.dp).height(72.dp).mangaCoverCard(8.dp))
                    Text(manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                MangaQuickAction(Icons.AutoMirrored.Outlined.ArrowForward, "查看详情") {
                    coverTransition?.select?.invoke(null)
                    onOpen(manga); dismiss()
                }
                MangaQuickAction(Icons.Outlined.BookmarkBorder, if (isFavorite(manga)) "移出书架" else "加入书架") {
                    onToggleFavorite(manga); dismiss()
                }
                if (!adultProfile) MangaQuickAction(Icons.Outlined.StarOutline, "各站评分") {
                    actionsManga = null
                    ratingsManga = manga
                }
            }
        }
    }
    ratingsManga?.let { DetailRatingSheet(it, onDismiss = { ratingsManga = null }) }
}

@Composable
private fun MangaQuickAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .motionPress(interaction, pressedScale = .985f).padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * A receipt belongs to the current query or work. The first snapshot (including
 * a restored cache) is already visible. Coalesce bursts only in the drawing layer.
 * A null receipt means the check is still open or produced no displayable data.
 */
@Composable
internal fun rememberSearchReceipt(owner: Any, receipt: Any?, active: Boolean): State<Float> {
    val enabled = active && LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
    if (!enabled) return remember { mutableStateOf(1f) }
    val phase = remember(owner) { Animatable(1f) }
    var previous by remember(phase) { mutableStateOf(receipt) }
    LaunchedEffect(phase, receipt) {
        if (previous == receipt) return@LaunchedEffect
        previous = receipt
        phase.snapTo(1f)
        if (receipt == null) return@LaunchedEffect
        delay(MangaMotion.StateSwapExit.toLong())
        phase.snapTo(0f)
        phase.animateTo(1f, tween(MangaMotion.SelectionSettle, easing = LinearEasing))
    }
    return phase.asState()
}

internal fun Modifier.searchReceipt(phase: State<Float>): Modifier = graphicsLayer {
    val t = phase.value
    val ramp = if (t < .28f) t / .28f else (1f - t) / .72f
    val lift = ramp * ramp * (3f - 2f * ramp)
    translationY = -2.dp.toPx() * lift
    scaleX = 1f + .035f * lift
    scaleY = scaleX
}

/** Only the first rows participate. One clock covers all lanes, even on an eight-column shelf. */
internal fun Modifier.mangaRowArrival(clock: State<Float>?, slot: Int, columns: Int, first: Int): Modifier {
    if (clock == null || slot < 0) return this
    val row = slot / columns
    if (row >= (if (columns == 1) 9 else 4)) return this
    val lane = (slot % columns) * 3 / columns
    return sceneArrival(clock, (first + row + lane).coerceAtMost(6), if (columns == 1) 10.dp else 14.dp)
}

/** Search results keep a bounded position history by query and source. */
@Composable
internal fun DiscoverySearchResults(
    state: BrowseState,
    expanded: Boolean,
    active: Boolean,
    maxHeight: Dp,
    repository: MangaRepository,
    onRetry: () -> Unit,
    onMore: () -> Unit,
    onOpen: (Manga) -> Unit,
    onTarget: (SearchTarget) -> Unit,
    onTag: (MangaTag) -> Unit,
    onRetryTags: () -> Unit,
    onRetrySource: (key: String, shown: List<FederatedSearchSource>) -> Unit,
    tagsOnly: Boolean = false,
    onTagQuery: ((String) -> Unit)? = null,
    backdrop: HazeState? = null,
    scopeInToolbar: Boolean = false,
    desktopMainContent: Boolean = false,
    desktopActions: ((Manga) -> List<DesktopMenuAction>)? = null,
    sourceControls: (@Composable (onPresenceChange: (Boolean) -> Unit) -> Unit)? = null,
    translationGroupAvailable: Boolean = true,
    recentCopyGroupTerms: List<String> = emptyList(),
    onCopyGroupTerm: ((String) -> Unit)? = null,
    onClearCopyGroupTerms: (() -> Unit)? = null,
    onEditQuery: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    history: List<ReadingProgress> = emptyList(),
    onContinue: ((ReadingProgress) -> Unit)? = null,
    searchPositions: LinkedHashMap<String, MangaSearchPosition>? = null,
) {
    val adultProfile = sourceControls != null
    val historyByWork = remember(history, adultProfile) {
        if (adultProfile) emptyMap() else history.discoveryProgressIndex()
    }
    val tagPanel = tagsOnly && platformKind == PlatformKind.DESKTOP
    val desktopSearch = desktopMainContent || tagPanel
    val windowsSearchRow = windowsPlatform && desktopMainContent && !tagsOnly && !adultProfile
    val phoneSearch = platformKind == PlatformKind.ANDROID && (scopeInToolbar || adultProfile) && !tagsOnly
    var retainedSearch by remember { mutableStateOf(state) }
    SideEffect { if (expanded) retainedSearch = state }
    val search = if (expanded) state else retainedSearch
    val searchKey = browseContentKey(search)
    val federated = search.isFederatedSearch
    var sourceChoices by remember(searchKey) { mutableStateOf<List<Manga>?>(null) }
    if (maxHeight <= 0.dp) return
    val positions = searchPositions ?: rememberSearchPositions(inMemoryOnly = adultProfile)
    val returningToResults = remember(searchKey) { searchKey in positions }
    val position = remember(searchKey) {
        val saved = positions.remove(searchKey) ?: MangaSearchPosition()
        positions[searchKey] = saved
        while (positions.size > 24) positions.remove(positions.keys.first())
        saved
    }
    val retainedResults = remember(position) { LazyGridState(position.index, position.offset) }
    DisposableEffect(position, retainedResults) {
        position.visible = retainedResults
        onDispose { position.detach(retainedResults) }
    }
    var selectedResultId by position.selected
    val keyboardNavigation = rememberKeyboardNavigation()
    var sourceToolsPresent by remember { mutableStateOf(false) }
    var ratingSelection by remember(searchKey) { mutableStateOf<Manga?>(null) }
    var refining by remember(searchKey) { mutableStateOf(false) }
    var reveal by remember(searchKey) { mutableStateOf<Pair<String, String>?>(null) }
    val contentActive = active && expanded && !refining && sourceChoices == null && ratingSelection == null && !sourceToolsPresent
    val transition = LocalMangaCoverTransition.current
    LaunchedEffect(active, expanded, searchKey) {
        if (!active || !expanded) {
            sourceChoices = null
            ratingSelection = null
            refining = false
            reveal = null
        }
    }
    fun markResult(work: Manga) {
        selectedResultId = work.id
        position.visit = MangaSearchVisit(work.sourceId, work.id, keyboardNavigation())
    }
    val openResult: (Manga) -> Unit = { manga ->
        if (contentActive) {
            markResult(manga)
            val matches = search.sourceMatches[manga.id].orEmpty()
            if (adultProfile && manga.id in search.sourceChoiceIds && matches.size > 1) {
                transition?.select?.invoke(null)
                sourceChoices = matches
            } else {
                sourceChoices = null
                onOpen(manga)
            }
        }
    }
    val openSource: (List<Manga>) -> Unit = { matches ->
        if (contentActive) {
            transition?.select?.invoke(null)
            if (matches.size == 1) onOpen(matches.first())
            else if (matches.isNotEmpty()) sourceChoices = matches
        }
    }
    LaunchedEffect(contentActive, retainedResults) { if (!contentActive) retainedResults.stopScroll() }
    var followStart by remember(retainedResults) {
        mutableStateOf(retainedResults.firstVisibleItemIndex == 0 && retainedResults.firstVisibleItemScrollOffset == 0)
    }
    LaunchedEffect(retainedResults) {
        snapshotFlow { retainedResults.isScrollInProgress }.collect { scrolling ->
            if (scrolling) followStart = false
        }
    }
    val merging = search.loading || search.refreshing || search.loadingMore ||
        search.emptySearchRecheckPending || search.searchSources.values.any { it.loading }
    LaunchedEffect(reveal, contentActive, search.items, search.sourceMatches, merging) {
        val target = reveal ?: return@LaunchedEffect
        if (!contentActive) return@LaunchedEffect
        fun ownsTarget(work: Manga) = work.sourceId == target.first && work.id == target.second
        val direct = search.items.indexOfFirst(::ownsTarget)
        // A later provider can replace the displayed representative during sheet dismissal.
        val index = if (direct >= 0) direct else search.items.indices.asSequence().filter { i ->
            search.sourceMatches[search.items[i].id].orEmpty().any(::ownsTarget)
        }.singleOrNull()
        if (index != null) {
            followStart = false
            selectedResultId = search.items[index].id
            retainedResults.requestScrollToItem(index)
        } else if (merging) return@LaunchedEffect
        reveal = null
    }
    // Set the target before the next measure. A post-layout correction would flash an
    // intermediate row when a higher-priority provider replaces the displayed cover.
    val rows = remember(retainedResults) { MangaResultRows() }
    SideEffect {
        rows.update(search, retainedResults, followStart, contentActive && reveal == null && position.visit == null)
    }
    val selectingTags = search.searchTarget == SearchTarget.TAG && search.selectedTags.isEmpty()
    val awaitingKeyword = search.query.isBlank() && search.selectedTags.isEmpty()
    val selectingCopyGroup = !tagsOnly && !adultProfile && translationGroupAvailable &&
        search.searchTarget == SearchTarget.TRANSLATION_GROUP
    // A restricted search can narrow its sources before the first query.
    if (awaitingKeyword && !selectingTags && !selectingCopyGroup && !adultProfile) return
    val showResults = search.isSearch && !selectingTags && !awaitingKeyword
    val offerReading = showResults && !tagsOnly && !adultProfile && onContinue != null &&
        search.searchTarget == SearchTarget.TITLE && maxHeight >= 400.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val readingIndex = if (offerReading && historyByWork.isNotEmpty() && search.items.size >= 3)
        remember(search.items, search.sourceMatches, federated, historyByWork) {
            SearchReadingIndex(search, historyByWork)
        } else null
    fun continueResult(id: String, record: ReadingProgress) {
        if (!contentActive || onContinue == null) return
        search.items.firstOrNull { it.id == id }?.let { markResult(it) } ?: return
        transition?.select?.invoke(null)
        onContinue(record)
    }
    val searchFocus = if (desktopMainContent || scopeInToolbar) LocalDesktopSearchFocus.current else null
    val rowTargets = if (searchFocus != null) remember(retainedResults) { mutableStateMapOf<String, FocusRequester>() } else null
    val canFocusResults = contentActive && showResults && search.items.isNotEmpty()
    // Freeze the first batch's order while the remaining providers merge their results.
    val resultClock = rememberSceneArrival(searchKey, canFocusResults && !returningToResults)
    val firstResults = remember(searchKey, search.items.isNotEmpty()) { search.items.take(10).map(Manga::id) }
    if (searchFocus != null && rowTargets != null && canFocusResults) DisposableEffect(searchFocus, retainedResults) {
        val enter: () -> Boolean = {
            position.visit = null
            val layout = retainedResults.layoutInfo
            val rows = layout.visibleItemsInfo
            // Prefer the first entirely visible work. A short window may only show a partial row.
            val selectedTarget = selectedResultId?.takeIf { id -> rows.any { it.key == id } }?.let(rowTargets::get)
            val target = selectedTarget ?: rows.firstNotNullOfOrNull { info ->
                if (info.offset.y >= layout.viewportStartOffset && info.offset.y + info.size.height <= layout.viewportEndOffset)
                    (info.key as? String)?.let(rowTargets::get) else null
            } ?: rows.firstNotNullOfOrNull { (it.key as? String)?.let(rowTargets::get) }
            target?.requestFocus() == true
        }
        searchFocus.results = enter
        onDispose { if (searchFocus.results === enter) searchFocus.results = null }
    }
    // Only a returning foreground may consume the marker. A fast source can publish unrelated
    // rows first. Wait for the work (including a newly grouped version) or the end of this merge.
    val currentSearch by rememberUpdatedState(search)
    val waitingForSources by rememberUpdatedState(merging)
    LaunchedEffect(contentActive, showResults, retainedResults, rowTargets) {
        if (!contentActive || !showResults) return@LaunchedEffect
        val visit = position.visit ?: return@LaunchedEffect
        fun interrupted() = position.visit !== visit || searchFocus?.editing == true ||
            retainedResults.isScrollInProgress
        fun findRow(): String? {
            if (interrupted()) return ""
            val snapshot = currentSearch
            snapshot.items.firstOrNull(visit::matches)?.let { return it.id }
            val replacement = snapshot.items.singleOrNull { work ->
                snapshot.sourceMatches[work.id].orEmpty().any(visit::matches)
            }
            return replacement?.id ?: if (waitingForSources) null else ""
        }
        val destination = snapshotFlow { findRow() }.first { it != null }.orEmpty()
        val index = currentSearch.items.indexOfFirst { it.id == destination }
        if (destination.isNotEmpty() && index >= 0 && !interrupted()) {
            followStart = false
            selectedResultId = destination
            withFrameNanos { }
            if (!interrupted() && retainedResults.layoutInfo.visibleItemsInfo.none { it.key == destination }) {
                val currentIndex = currentSearch.items.indexOfFirst { it.id == destination }
                if (currentIndex >= 0) retainedResults.scrollToItem(currentIndex)
            }
            if (visit.keyboard && rowTargets != null && keyboardNavigation()) {
                snapshotFlow {
                    interrupted() || rowTargets[destination] != null || currentSearch.items.none { it.id == destination }
                }.first { it }
                withFrameNanos { }
                if (!interrupted() && keyboardNavigation() &&
                    retainedResults.layoutInfo.visibleItemsInfo.any { it.key == destination })
                    rowTargets[destination]?.requestFocus()
            }
        }
        if (position.visit === visit) position.visit = null
    }
    val initialSearchWait = showResults && search.items.isEmpty() &&
        (search.loading || search.refreshing || search.loadingMore || search.emptySearchRecheckPending)
    val slowSearch = (desktopSearch || phoneSearch) && rememberDelayedBusy(initialSearchWait && contentActive)
    val desktopMotion = desktopSearch && contentActive && LocalMotionEnabled.current
    // Only the waiting or empty state uses this fade. Real results have their own row sequence.
    val awaitingInk = if (desktopMotion) animateFloatAsState(if (slowSearch) 1f else 0f,
        tween(if (slowSearch) MangaMotion.Quick else MangaMotion.Content, easing = MangaMotion.EnterEasing),
        label = "desktop-search-arrival") else null
    val arrival = if (awaitingInk == null) Modifier else Modifier.graphicsLayer {
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = 1f - .20f * awaitingInk.value
        translationY = 4.dp.toPx() * awaitingInk.value
    }
    var firstBatch by remember(searchKey) { mutableStateOf<Set<String>?>(null) }
    if (desktopSearch && federated && search.items.isNotEmpty() && firstBatch == null) {
        SideEffect { firstBatch = search.items.mapTo(hashSetOf(), Manga::id) }
    }
    val animateMatches = desktopMotion && federated && followStart && firstBatch != null && !retainedResults.isScrollInProgress
    // A failed refresh can leave a perfectly usable cached count on screen.
    // Only a confirmed replacement (even at the same count) settles that number.
    val countReceipt = rememberSearchReceipt(searchKey,
        if (search.items.isNotEmpty() && !search.fromCache && search.error == null &&
            !search.loading && !search.refreshing && !search.loadingMore &&
            search.searchSources.values.none { it.loading }) search.updatedAt to search.items.size else null,
        contentActive && showResults && !retainedResults.isScrollInProgress)
    val showCacheStatus = showResults && backdrop != null && !adultProfile
    val showSourceSummary = federated && search.searchSources.isNotEmpty() && sourceControls == null
    val showSummary = showSourceSummary ||
        (showResults && (desktopSearch || search.items.isNotEmpty())) || showCacheStatus
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val searchTail = if (desktopSearch && !adultProfile) remember(search.items) { browsePageTail(search.items, Manga::id) }
        else emptyMap()
    if (desktopSearch) DesktopBrowsePagination(search,
        enabled = contentActive && showResults,
        nearEnd = { count ->
            val info = retainedResults.layoutInfo
            if (adultProfile) info.totalItemsCount == count + 1 &&
                (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 5
            else !retainedResults.lastScrolledBackward && (retainedResults.lastScrolledForward || !retainedResults.canScrollForward) &&
                info.nearBrowsePage(searchTail) { it == "search-result" }
        }, onMore = onMore)
    CompositionLocalProvider(LocalBrowseWarmupEnabled provides (contentActive && !adultProfile),
        LocalMangaMetricsVisible provides (contentActive && !adultProfile)) {
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = maxHeight)) {
        val desktopPair = desktopMainContent && !adultProfile &&
            mediaSearchFitsTwoColumns(maxWidth, this.maxHeight, fontScale)
        val index = desktopMainContent && !desktopPair && fitsDesktopIndex(maxWidth)
        // Measure the panel itself. Window size can be several times the width of a tool sheet.
        // A single keyed grid keeps the same work anchors across the one/two-column breakpoint.
        val scrollbarRoom = if (desktopSearch) 12.dp else 0.dp
        val gutter = 16.dp
        val minTileWidth = 82.dp + 228.dp * fontScale
        val paired = desktopPair || (tagPanel && maxWidth - scrollbarRoom >= minTileWidth * 2 + gutter)
        BrowseCoverWarmup(search.items, repository, contentActive && showResults && !adultProfile,
            retainedResults, columns = if (paired) 2 else 1)
        val inlineSummary = tagPanel && showSummary && search.selectedTags.isNotEmpty() &&
            maxWidth >= 524.dp * fontScale
        val fullRowActions = phoneSearch && maxWidth < 180.dp + 100.dp * fontScale
        val contentRoom = (this.maxHeight - if (tagsOnly) 0.dp else 16.dp).coerceAtLeast(0.dp)
        val shortcutFits = contentRoom >= 380.dp * fontScale && maxWidth >= 264.dp * fontScale
        val resultReserve = if (showResults) minOf(contentRoom * .5f, 120.dp * fontScale) else 0.dp
        val controlsRoom = (contentRoom - resultReserve).coerceAtLeast(0.dp)
        val fixedScope = (if (tagsOnly || scopeInToolbar) 0.dp else 42.dp) +
            (if (search.selectedTags.isEmpty()) 0.dp else 42.dp) +
            if (showSummary && !inlineSummary) if (showCacheStatus || showSourceSummary) 44.dp else 28.dp else 0.dp
        // Short windows scroll the whole control strip. Never shrink the picker to just its input.
        val choicesRoom = if (tagPanel) (controlsRoom - fixedScope).coerceIn(
            168.dp * fontScale, if (showResults) 228.dp * fontScale else Dp.Infinity)
            else (controlsRoom - fixedScope).coerceIn(0.dp, 200.dp)
        val resultSurface = if (phoneSearch && (showResults || !adultProfile)) {
            val access = LocalPlatformAccessibilityPreferences.current
            Modifier.background(MaterialTheme.colorScheme.surface.copy(
                alpha = if (access.reduceTransparency || access.increaseContrast) 1f else .94f))
                .semantics { paneTitle = "搜索结果" }
        } else Modifier
        Column(Modifier.then(if (desktopMainContent)
                Modifier.align(Alignment.TopCenter).fillMaxHeight()
                    .semantics { paneTitle = "搜索结果" }.focusGroup()
                else Modifier)
            .fillMaxWidth().heightIn(max = this.maxHeight).then(resultSurface)
            .padding(horizontal = if (desktopMainContent) 12.dp else if (tagsOnly) 0.dp else 8.dp,
                vertical = if (tagsOnly) 0.dp else 8.dp)
            .motionInputGate(active && expanded && sourceChoices == null && ratingSelection == null)) {
            // Chrome receives a finite share before the result list is measured. Even the
            // expanded tag/source directory can scroll here instead of measuring the list to zero.
            Column(Modifier.fillMaxWidth().heightIn(max = controlsRoom)
                .verticalScroll(rememberScrollState(), enabled = contentActive)) {
                // The toolbar keeps its owner's active state while its retained overlays
                // freeze only the results and search controls beneath them.
                sourceControls?.invoke { sourceToolsPresent = it }
                Column(Modifier.fillMaxWidth().motionInputGate(contentActive)) {
                    val summary: @Composable () -> Unit = {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = if (showCacheStatus) 44.dp else 28.dp)
                                .padding(horizontal = if (tagsOnly) 0.dp else 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (showSourceSummary) key(searchKey) {
                                SearchSourceProgress(search, backdrop, contentActive, onRetrySource,
                                    Modifier.weight(1f), index)
                            }
                            else Spacer(Modifier.weight(1f))
                            if (desktopSearch && showResults && search.items.isEmpty() && initialSearchWait) {
                                Text("正在查找作品…", modifier = Modifier.semantics {
                                    liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
                                }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else if (!adultProfile && !tagsOnly && showResults && search.items.size >= 2) {
                                TextButton(onClick = { refining = true }, enabled = contentActive,
                                    modifier = Modifier.heightIn(min = 48.dp).searchReceipt(countReceipt)
                                        .semantics(mergeDescendants = true) { contentDescription = "在已载入的${search.items.size}部中查找" },
                                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Icon(Icons.Outlined.Search, null, Modifier.size(16.dp))
                                    Text(" ${search.items.size} 部", style = MaterialTheme.typography.labelMedium)
                                }
                            } else if (showResults && search.items.isNotEmpty()) Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.searchReceipt(countReceipt).semantics(mergeDescendants = true) {
                                    contentDescription = "已显示${search.items.size}本漫画" +
                                        if (search.hasMore) "，可继续加载" else ""
                                }) {
                                Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(if (index || !showSourceSummary && !showCacheStatus) "已载入 ${search.items.size} 部"
                                    else "${search.items.size} 部", maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (search.loading && !federated)
                                    CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
                            }
                            if (showCacheStatus && backdrop != null) BrowseCacheStatus(search, backdrop,
                                active = contentActive, onRefresh = onRefresh,
                                modifier = Modifier.size(if (tagPanel) 34.dp else 44.dp))
                        }
                    }
                    SearchScopeBar(search.searchTarget, search.query, search.selectedTags, search.availableTags,
                        search.tagsLoading, search.tagsError, onTarget, onTag, onRetryTags, tagsOnly = tagsOnly,
                        onTagQuery = onTagQuery, maxChoicesHeight = choicesRoom, showScope = !scopeInToolbar,
                        translationGroupAvailable = translationGroupAvailable,
                        trailingSummary = if (inlineSummary) ({
                            val allocatedWidth = when {
                                showSourceSummary -> 254.dp
                                showCacheStatus -> 118.dp
                                else -> 80.dp
                            }
                            Box(Modifier.width(allocatedWidth * fontScale)) { summary() }
                        }) else null)
                    if (showSummary && !inlineSummary) summary()
                    if (readingIndex != null && readingIndex.shortcuts.isNotEmpty() && shortcutFits) key(searchKey) {
                        SearchReadingChooser(readingIndex.shortcuts, repository, contentActive, ::continueResult)
                    }
                    if (offerReading && shortcutFits && historyByWork.isNotEmpty() && search.items.isEmpty() &&
                        !initialSearchWait && !search.emptySearchRecheckPending && search.searchSources.values.none { it.loading }) {
                        key(searchKey) {
                            LocalSearchHistory(search.query, historyByWork, repository, contentActive) { record ->
                                if (contentActive && historyByWork[record.manga.sourceId to record.manga.id] === record) {
                                    transition?.select?.invoke(null)
                                    onContinue?.invoke(record)
                                }
                            }
                        }
                    }
                    if (selectingCopyGroup && (recentCopyGroupTerms.isNotEmpty() || awaitingKeyword)) {
                        RecentCopyGroupSearches(recentCopyGroupTerms, search.query, onCopyGroupTerm, onClearCopyGroupTerms)
                    }
                }
            }
            if (index && showResults && (search.items.isNotEmpty() || initialSearchWait))
                DesktopIndexLabels("正文来源", if (adultProfile) null else "热度与评分", modifier = Modifier.padding(end = 12.dp))
            when {
                selectingTags || awaitingKeyword || !search.isSearch -> Unit
                phoneSearch && search.items.isEmpty() && initialSearchWait ->
                    PhoneSearchWait(slowSearch, Modifier.weight(1f, fill = false))
                search.items.isEmpty() && !desktopSearch && initialSearchWait -> Box(
                    Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator(Modifier.size(20.dp).semantics { contentDescription = "正在查找漫画" },
                    strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                search.items.isEmpty() -> SearchFeedback(
                    search, index, adultProfile, contentActive, slowSearch, onEditQuery,
                    onRetry, onMore, onTarget, onTag, desktopSearch,
                    Modifier.weight(1f, fill = desktopMainContent).fillMaxWidth().then(arrival), paired = paired)
                else -> Box(Modifier.fillMaxWidth().weight(1f, fill = desktopMainContent).motionInputGate(contentActive)) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(if (paired) 2 else 1),
                        state = retainedResults,
                        userScrollEnabled = contentActive,
                        modifier = Modifier.fillMaxWidth().then(if (desktopMainContent) Modifier.fillMaxHeight() else Modifier)
                            .desktopSearchPaneKey(searchFocus?.field?.takeIf { canFocusResults }?.let { field ->
                                { field.tryAttachedFocus() }
                            }),
                        contentPadding = PaddingValues(end = scrollbarRoom, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (paired) gutter else 0.dp),
                        verticalArrangement = Arrangement.spacedBy(if (phoneSearch) 6.dp else 2.dp),
                    ) {
                        items(search.items, key = Manga::id, contentType = { "search-result" }) { manga ->
                            val rowFocus = if (rowTargets != null) {
                                val requester = remember(manga.id) { FocusRequester() }
                                DisposableEffect(retainedResults, manga.id, requester) {
                                    rowTargets[manga.id] = requester
                                    onDispose { if (rowTargets[manga.id] === requester) rowTargets.remove(manga.id) }
                                }
                                Modifier.focusRequester(requester).onFocusChanged { focus ->
                                    if (focus.hasFocus && selectedResultId != manga.id) position.visit = null
                                }
                            } else Modifier
                            val placement = if (animateMatches) Modifier.animateItem(
                                fadeInSpec = if (firstBatch?.contains(manga.id) == false) tween(MangaMotion.Quick) else null,
                                fadeOutSpec = null,
                                placementSpec = spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness)) else Modifier
                            val row: @Composable () -> Unit = {
                                DesktopBrowseActions(desktopActions?.invoke(manga).orEmpty(), contentActive) {
                                    val direct = if (federated) search.sourceMatches[manga.id].orEmpty().ifEmpty { listOf(manga) }
                                        else emptyList()
                                    val aligned = if (adultProfile) emptyList() else search.alignedTagSources[manga.id].orEmpty()
                                    val record = if (readingIndex != null) readingIndex.records[manga.id]
                                        else searchResumeRecord(manga, direct, historyByWork)
                                    val resumeSource = record?.manga?.takeUnless {
                                        it.sourceId == manga.sourceId && it.id == manga.id
                                    }?.let { it.sourceName.ifBlank { sourceDisplayName(it.sourceId) } }
                                    val compactPhoneResult = phoneSearch && !adultProfile
                                    val shownRecord = if ((compactPhoneResult || windowsSearchRow) && record != null &&
                                        repository is UnifiedMangaRepository) {
                                        val caption = copyShelfChapterCaption(repository.copy, record.manga, record.chapterId, record.chapterTitle)
                                        if (caption == record.chapterTitle) record else record.copy(chapterTitle = caption)
                                    } else record
                                    val slot = if (resultClock != null) firstResults.indexOf(manga.id) else -1
                                    SearchResultRow(manga, repository, "search-$searchKey",
                                        modifier = rowFocus.mangaRowArrival(resultClock, slot, if (paired) 2 else 1, 0),
                                        lastSelected = selectedResultId == manga.id,
                                        resume = if (record != null && onContinue != null) {
                                            { SearchResumeAction(shownRecord ?: record, contentActive, phoneSearch,
                                                quietPhone = compactPhoneResult, backdrop = backdrop,
                                                resumeSource = resumeSource) {
                                                continueResult(manga.id, record)
                                            } }
                                        } else null,
                                        desktop = desktopSearch, index = index, query = search.query, phone = phoneSearch,
                                        compactResult = tagPanel || desktopPair, windowsSearchRow = windowsSearchRow,
                                        onRatings = if (desktopSearch && !adultProfile) ({
                                            if (contentActive) ratingSelection = manga
                                        }) else null,
                                        fullRowActions = fullRowActions,
                                        phoneRecord = shownRecord.takeIf { phoneSearch && onContinue != null },
                                        resumeSource = resumeSource, horizontalInset = if (tagsOnly) 0.dp else 6.dp,
                                        adultProfile = adultProfile,
                                        bodySources = direct, alignedSources = aligned,
                                        tagSearch = search.searchTarget == SearchTarget.TAG,
                                        onSource = if (federated) { matches ->
                                            if (contentActive) {
                                                markResult(manga)
                                                openSource(matches)
                                            }
                                        } else null) { openResult(manga) }
                                }
                            }
                            if (desktopSearch) Box(placement) { row() } else row()
                        }
                        if (search.hasMore || search.loadingMore) {
                            item(key = "search-more", span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    if (search.loadingMore) {
                                        CircularProgressIndicator(Modifier.padding(12.dp).size(19.dp), strokeWidth = 2.dp)
                                    } else if (search.error == null) TextButton(onClick = onMore,
                                        enabled = contentActive && !search.loading && !search.refreshing) {
                                        Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                                        Text("显示更多结果", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                        if (search.error != null) item(key = "search-error", span = { GridItemSpan(maxLineSpan) }) {
                            if (desktopSearch) CatalogueState("部分结果暂未载入", search.error, selectableDetail = true) {
                                TextButton(onClick = onRetry, enabled = contentActive && !search.loadingMore) {
                                    Text("重新载入")
                                }
                            } else Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(search.error, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = onRetry, enabled = contentActive) { Text("重试") }
                            }
                        }
                    }
                    if (desktopSearch) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                        DesktopVerticalScrollbar(retainedResults, Modifier.fillMaxHeight().padding(end = 2.dp))
                    }
                }
            }
        }
    }
    if (refining && expanded && active && !adultProfile) key(searchKey) {
        SearchWithinResults(search, repository, historyByWork, backdrop, onDismiss = { refining = false }) { book ->
            reveal = book.sourceId to book.id
        }
    }
    ratingSelection?.let { DetailRatingSheet(it, backdrop, onDismiss = { ratingSelection = null }) }
    sourceChoices?.let { matches ->
        FederatedSearchChoices(matches, repository, backdrop, onDismiss = { sourceChoices = null },
            onOpen = { manga -> sourceChoices = null; onOpen(manga) })
    }
    }
}

@Composable
private fun SearchFeedback(search: BrowseState, index: Boolean, adult: Boolean, active: Boolean, showSkeleton: Boolean,
    onEdit: (() -> Unit)?, onRetry: () -> Unit, onMore: () -> Unit, onTarget: (SearchTarget) -> Unit,
    onTag: (MangaTag) -> Unit, desktop: Boolean, modifier: Modifier = Modifier, paired: Boolean = false) {
    val loading = search.loading || search.refreshing || search.loadingMore || search.emptySearchRecheckPending
    val failures = search.searchSources.values.filter { it.error != null }
    val allFailed = search.searchSources.isNotEmpty() && failures.size == search.searchSources.size
    val scroll = rememberScrollState()
    Box(modifier) {
        Column(Modifier.fillMaxWidth().then(if (desktop) Modifier.fillMaxHeight() else Modifier)
            .verticalScroll(scroll).padding(end = if (desktop) 12.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (loading) {
                if (showSkeleton) repeat(4) {
                    if (paired) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        repeat(2) { Box(Modifier.weight(1f)) { SearchResultPlaceholder(index, adult) } }
                    } else SearchResultPlaceholder(index, adult)
                }
            } else {
                val tag = search.selectedTags.lastOrNull().takeIf { search.searchTarget == SearchTarget.TAG }
                val title = when {
                    allFailed -> "搜索来源暂不可用"
                    failures.isNotEmpty() -> "已返回的来源里没有匹配"
                    search.error != null -> "搜索未完成"
                    tag != null -> "没有符合这组标签的作品"
                    search.searchTarget == SearchTarget.AUTHOR -> "没有找到这位作者的作品"
                    search.searchTarget == SearchTarget.TRANSLATION_GROUP -> "没有找到这个汉化组的作品"
                    else -> "没有找到匹配的作品"
                }
                val detail = when {
                    allFailed -> failures.singleOrNull()?.error ?: "${failures.size} 个来源均未返回结果，可以重试。"
                    search.error != null -> search.error
                    failures.isNotEmpty() -> failures.joinToString("、") { it.sourceName } + " 暂未返回结果。"
                    search.hasMore -> "当前页没有匹配项，还可以继续查找后续页。"
                    tag != null -> "可以移除最近选中的标签「${tag.name}」，扩大查找范围。"
                    else -> "试试缩短关键词，或使用作品的其他译名。"
                }
                if (search.error != null || failures.isNotEmpty()) RecoveryHint(active)
                CatalogueState(title, detail, selectableDetail = search.error != null) {
                    if (search.error != null || failures.isNotEmpty()) TextButton(onClick = onRetry, enabled = active,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (failures.isEmpty()) "重新查找" else "重试 ${failures.size} 个失败来源")
                    }
                    if (search.hasMore && search.error == null) TextButton(onClick = onMore, enabled = active) {
                        Text("继续查找")
                    }
                    if (tag != null) TextButton(onClick = { onTag(tag) }, enabled = active) {
                        Text(if (search.selectedTags.size > 1) "移除最后一个标签" else "重选标签")
                    } else {
                        if (onEdit != null) TextButton(onClick = onEdit, enabled = active) { Text("修改关键词") }
                        if (search.searchTarget == SearchTarget.AUTHOR && search.query.isNotBlank())
                            TextButton(onClick = { onTarget(SearchTarget.TITLE) }, enabled = active) { Text("按作品名查找") }
                    }
                }
            }
        }
        if (desktop) DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
internal fun RankingControls(
    state: BrowseState,
    onPeriod: (RankPeriod) -> Unit,
    onAudience: (RankAudience) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: HazeState? = null,
    active: Boolean = true,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium)
    val labelWidth = with(density) {
        RankPeriod.entries.maxOf {
            measurer.measure(it.label, style, maxLines = 1).size.width
        }.toDp()
    }
    val choiceWidth = maxOf(44.dp, labelWidth + 16.dp)
    val periodWidth = choiceWidth * RankPeriod.entries.size
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        val inlineRefresh = backdrop == null || maxWidth >= periodWidth + 136.dp
        val toolsWidth = if (backdrop != null && inlineRefresh) 132.dp else 88.dp
        val tools: @Composable () -> Unit = {
            RankingAudienceToggle(state.audience, onAudience, Modifier.width(44.dp))
            if (backdrop != null) BrowseCacheStatus(state, backdrop, active,
                onRefresh = if (inlineRefresh) null else onRefresh)
            if (inlineRefresh) DiscoveryRefresh(state, onRefresh, active)
        }
        if (fitsDesktopIndex(maxWidth, 620.dp)) {
            Row(Modifier.fillMaxWidth().motionInputGate(active), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DesktopIndexNote("榜期")
                RankingPeriods(state.period, onPeriod, Modifier.width(periodWidth + 28.dp))
                DesktopIndexNote("分区", Modifier.padding(start = 8.dp))
                MotionTabs(state.audience.ordinal, RankAudience.entries.map { it.label },
                    onSelect = { if (active) onAudience(RankAudience.entries[it]) }, role = Role.RadioButton,
                    modifier = Modifier.width(110.dp * density.fontScale.coerceAtLeast(1f)),
                    treatment = MotionTabTreatment.Soft, controlHeight = 36.dp, fontSize = 12.sp,
                    indicatorHeight = 30.dp, fullWidthIndicator = true)
                Spacer(Modifier.weight(1f))
                if (backdrop != null) BrowseCacheStatus(state, backdrop, active)
                DiscoveryRefresh(state, onRefresh, active)
            }
        } else if (maxWidth >= periodWidth + toolsWidth + 4.dp) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RankingPeriods(state.period, onPeriod, Modifier.weight(1f))
                Spacer(Modifier.width(4.dp))
                tools()
            }
        } else {
            val wrapLabels = maxWidth < periodWidth
            Column(Modifier.fillMaxWidth()) {
                RankingPeriods(state.period, onPeriod, Modifier.fillMaxWidth(), wrapLabels = wrapLabels)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) { tools() }
            }
        }
    }
}

@Composable
private fun RankingPeriods(period: RankPeriod, onPeriod: (RankPeriod) -> Unit, modifier: Modifier, wrapLabels: Boolean = false) {
    val density = LocalDensity.current
    val height = if (wrapLabels) maxOf(44.dp, with(density) { 28.sp.toDp() + 16.dp }) else 44.dp
    MotionTabs(selected = period.ordinal, labels = RankPeriod.entries.map { it.label },
        onSelect = { onPeriod(RankPeriod.entries[it]) }, role = Role.RadioButton,
        modifier = modifier, fontSize = 12.sp, controlHeight = height,
        treatment = MotionTabTreatment.Underline,
        indicator = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f),
        muted = MaterialTheme.colorScheme.onSurface.copy(alpha = .44f),
        selectedFontWeight = FontWeight.Medium, unselectedFontWeight = FontWeight.Normal,
        itemContent = { index, selected, color ->
            val label = RankPeriod.entries[index].label
            Text(label, color = color, fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.Center,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = if (wrapLabels) 2 else 1,
                modifier = Modifier.semantics { contentDescription = label })
        })
}

@Composable
private fun RankingAudienceToggle(audience: RankAudience, onAudience: (RankAudience) -> Unit, modifier: Modifier) {
    val next = RankAudience.entries[(audience.ordinal + 1) % RankAudience.entries.size]
    val interaction = remember { MutableInteractionSource() }
    val motion = LocalMotionEnabled.current
    val depth = animateFloatAsState(
        if (audience == RankAudience.FEMALE) 1f else 0f,
        if (motion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(),
        label = "audience-depth",
    )
    val femaleInFront by remember { derivedStateOf { depth.value >= .5f } }
    val colors = MaterialTheme.colorScheme
    val light = colors.surface.luminance() > .5f
    Box(modifier.height(44.dp)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "切换到${next.label}", onClick = { onAudience(next) })
        .semantics(mergeDescendants = true) {
            contentDescription = "榜单分类"
            stateDescription = audience.label
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(38.dp).motionPress(interaction, pressedScale = .94f),
            contentAlignment = Alignment.Center) {
            // Both faces retain their identity. The rear face travels around the front one,
            // so rapid taps reverse the same depth motion without replacing either icon.
            RankAudience.entries.forEach { shown ->
                val female = shown == RankAudience.FEMALE
                val tint = if (female) {
                    if (light) Color(0xFFAF587D) else Color(0xFFE3A0BC)
                } else {
                    if (light) Color(0xFF426F9D) else Color(0xFF91BDE6)
                }
                Box(Modifier.size(26.dp)
                    .zIndex(if (female == femaleInFront) 1f else 0f)
                    .clearAndSetSemantics {}
                    .graphicsLayer {
                        val progress = depth.value
                        val front = if (female) progress else 1f - progress
                        val arc = sin(progress * PI).toFloat()
                        translationX = (3f - 3f * front + (if (female) 9f else -9f) * arc).dp.toPx()
                        translationY = (-2f + 2f * front).dp.toPx()
                        scaleX = .48f + .52f * front
                        scaleY = scaleX
                        alpha = .035f + .965f * front * front
                        rotationY = (if (female) -1f else 1f) * 18f * arc
                        cameraDistance = 16.dp.toPx()
                    }, contentAlignment = Alignment.Center) {
                    Icon(if (female) Icons.Outlined.Female else Icons.Outlined.Male,
                        contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@Composable
private fun rememberFeaturedIds(state: BrowseState, adultProfile: Boolean): List<String> {
    var savedEdition by rememberSaveable { mutableStateOf("") }
    var savedIds by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    if (adultProfile) return emptyList()
    if (state.mode != DiscoveryMode.RECOMMENDED || state.items.isEmpty()) return savedIds

    val today = localToday()
    val day = today.year * 366 + today.dayOfYear
    val edition = "${browseContentKey(state)}:$day"
    val picks = remember(state.items, edition, savedEdition, savedIds) {
        // Appending a page normally leaves all four jackets intact. Stop at the
        // last surviving ID instead of materializing a set for the whole feed.
        if (edition == savedEdition && savedIds.size == 4) {
            val missing = savedIds.toMutableSet()
            for (work in state.items) {
                if (work.coverUrl.isNotBlank() && missing.remove(work.id) && missing.isEmpty()) return@remember savedIds
            }
        }
        val available = state.items.asSequence().filter { it.coverUrl.isNotBlank() }.map(Manga::id).toCollection(LinkedHashSet())
        val retained = if (edition == savedEdition) savedIds.filter { it in available } else emptyList()
        if (retained.size == 4) savedIds else {
            val candidates = available.toList()
            val daily = if (candidates.size <= 4) candidates else List(4) { index ->
                candidates[(day % candidates.size + index) % candidates.size]
            }
            ArrayList((retained + daily).distinct().take(4))
        }
    }
    // Persist identities only. Appending a grid page keeps the gallery order and refreshed
    // records still supply the current cover, title and metrics for each surviving work.
    SideEffect {
        savedEdition = edition
        savedIds = picks
    }
    return picks
}

private enum class DiscoveryShelf(val label: String) {
    TODAY("今日精选"), PICKS("为你选"), READING("接着读"), CATALOG("全部"),
}

@Composable
private fun DiscoveryPane(
    state: BrowseState,
    positions: LinkedHashMap<String, MangaBrowsePosition>,
    repository: MangaRepository,
    featuredIds: List<String>,
    favorites: List<Manga>,
    history: List<ReadingProgress>, onContinue: ((ReadingProgress) -> Unit)?,
    onChapterHistory: ((ReadingProgress) -> Unit)?, isFavorite: (Manga) -> Boolean,
    columns: Int,
    onColumnsChange: (Int) -> Unit,
    backdrop: HazeState,
    active: Boolean,
    canAutoAdvance: Boolean,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onMore: () -> Unit,
    onManageSources: (() -> Unit)?,
    prepareNextPage: (suspend (BrowseState) -> Unit)?,
    onReconnect: ((Long) -> Unit)?,
    onExplore: (() -> Unit)?,
    sourceHeader: (@Composable () -> Unit)?,
    onRetrySourceFilters: (() -> Unit)?,
    adultProfile: Boolean,
    onOpen: (Manga) -> Unit,
    onManage: (Manga) -> Unit,
    onRatings: (Manga) -> Unit,
    desktopActions: (Manga) -> List<DesktopMenuAction>,
    topPadding: Dp,
    onArtworkVisibility: (Boolean) -> Unit,
) {
    val paneKey = browseContentKey(state)
    var layoutPopup by remember(paneKey) { mutableStateOf(false) }
    var cachePopup by remember(paneKey) { mutableStateOf(false) }
    val layoutPresent = layoutPopup || cachePopup
    val returningToPane = remember(positions, paneKey) { paneKey in positions }
    val place = remember(positions, paneKey) {
        val saved = positions.remove(paneKey) ?: MangaBrowsePosition()
        positions[paneKey] = saved
        while (positions.size > 24) positions.remove(positions.keys.first())
        saved
    }
    val initialLoad = state.loading && state.items.isEmpty()
    val ranking = state.mode == DiscoveryMode.RANKING
    val recommended = state.mode == DiscoveryMode.RECOMMENDED
    val aggregateAdult = adultProfile && state.sourceScope.startsWith("scoped:*:")
    val booksBySource = remember(state.items, adultProfile, aggregateAdult, ranking) {
        if (adultProfile && (aggregateAdult || ranking)) state.items.groupBy(Manga::sourceId) else emptyMap()
    }
    val displayedBooks = remember(state.items, state.searchSources.keys, aggregateAdult, ranking) {
        if (!aggregateAdult || ranking) state.items
        else {
            // Keep each site's own order. In the combined view a faster response
            // must not bury all the other sites several pages below it.
            val lanes = (state.searchSources.keys + booksBySource.keys).mapNotNull(booksBySource::get)
            buildList(state.items.size) {
                repeat(lanes.maxOfOrNull { it.size } ?: 0) { index ->
                    lanes.forEach { lane -> lane.getOrNull(index)?.let { add(it) } }
                }
            }
        }
    }
    val motion = LocalMotionEnabled.current
    val firstEntranceIndex = remember(place) { place.index }
    // Returning through a shared cover or restoring a tab keeps its original geometry.
    // The ranking already follows the selected tab's transition.
    val paneClock = rememberSceneArrival(paneKey, active && !returningToPane && !ranking && !initialLoad)
    // Controls that were already present over placeholders remain visible when the covers arrive.
    val controlsClock = if (remember(paneKey) { initialLoad }) null else paneClock
    val bookPlacement = remember(motion) {
        if (motion) spring<IntOffset>(MangaMotion.NavigationDamping, MangaMotion.GestureStiffness,
            visibilityThreshold = IntOffset(1, 1)) else snap()
    }
    // A cached history entry can outlive a source's installation or profile. Re-evaluate
    // eligibility on registry changes, without rebuilding the index on unrelated catalogue updates.
    val unified = repository as? UnifiedMangaRepository
    val allowHistory = !adultProfile && !ranking && !state.sourceScope.startsWith("scoped:")
    val eligible = if (allowHistory && unified != null && (history.isNotEmpty() || favorites.isNotEmpty())) {
        val revision by unified.catalogRevision.collectAsStateWithLifecycle()
        remember(unified, revision) { unified.enabledSources(adult = false).filterNot(unified::isAdultSource).toSet() }
    } else emptySet()
    val progressIndex = remember(history, allowHistory, unified, eligible) {
        when {
            !allowHistory -> emptyMap()
            unified == null -> history.discoveryProgressIndex()
            else -> history.discoveryProgressIndex(eligible)
        }
    }
    val picks = if (recommended && allowHistory && (progressIndex.isNotEmpty() || favorites.isNotEmpty()) &&
        rememberPersonalPicksEnabled(TodayKind.MANGA)) {
        remember(state.items, progressIndex, eligible, unified, favorites) {
            val candidates = state.items.take(96).filter { book ->
                (unified == null || book.sourceId in eligible && unified.canAssociateWorkSource(book, book.sourceId)) &&
                    !isFavorite(book)
            }
            val saved = favorites.take(48).filter { book ->
                unified == null || book.sourceId in eligible && unified.canAssociateWorkSource(book, book.sourceId)
            }
            val recent = progressIndex.values.asSequence().take(64).filter { record ->
                unified == null || unified.canAssociateWorkSource(record.manga, record.manga.sourceId)
            }.associateBy { it.manga.sourceId to it.manga.id }
            readingPicks(candidates.filterNot { (it.sourceId to it.id) in progressIndex },
                recent, favorites = saved).take(24)
        }
    } else emptyList()
    // Only expose a work outside its original feed when its exact source and identity are
    // still valid. Never replace empty public recommendations with private titles automatically.
    val recentStage = if (recommended && allowHistory && onContinue != null && unified != null &&
        (platformKind == PlatformKind.ANDROID || platformKind == PlatformKind.DESKTOP)) remember(unified, progressIndex) {
        progressIndex.values.asSequence().filter { record ->
            val book = record.manga
            record.updatedAt > 0L && book.title.isNotBlank() &&
                unified.canAssociateWorkSource(book, book.sourceId)
        }.map { it.manga }.distinctBy(Manga::id).take(12).toList()
    } else emptyList()
    var requestedShelf by place.shelf
    val mixedSources = when {
        !adultProfile -> false
        booksBySource.isNotEmpty() -> booksBySource.size > 1
        else -> remember(state.items) {
            val firstSource = state.items.firstOrNull()?.sourceId
            state.items.any { it.sourceId != firstSource }
        }
    }
    val desktop = platformKind == PlatformKind.DESKTOP
    val androidManga = platformKind == PlatformKind.ANDROID && !adultProfile
    val coverPlaceholders = !ranking && columns != 1 && (androidManga || adultProfile || desktop)
    val rankGutter = if (ranking) browseRankGutter(state.items, booksBySource) else 0.dp
    dev.mangaflow.ui.motion.MotionRefreshBox(
        enabled = active && !state.loading && !state.loadingMore, refreshing = state.refreshing,
        onRefresh = onRefresh, indicatorTop = topPadding + 4.dp,
        showRefreshingIndicator = false,
    ) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val editorial = desktop && recommended && !adultProfile
    val sidePadding = MangaLayout.sidePadding(maxWidth)
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val indexed = fitsDesktopIndex(maxWidth)
    val gap = when {
        editorial && indexed -> 24.dp
        desktop && indexed -> 20.dp
        desktop -> 14.dp
        columns == 4 -> 8.dp
        else -> 10.dp
    }
    // A saved count is a maximum. Desktop artwork keeps a readable target size,
    // and sparse/list modes get their own line width instead of enlarging posters.
    val visibleColumns = when {
        ranking || columns == 1 -> 1
        desktop && columns == 0 -> MangaLayout.automaticDesktopColumns(maxWidth, fontScale, gap, sidePadding)
        else -> MangaLayout.columns(maxWidth, columns,
            (if (desktop) 156.dp else if (columns == 4) 68.dp else 88.dp) * fontScale, gap, sidePadding)
    }
    // Leave one full catalogue row after the recommendations. An explicit “全部” view
    // still offers the complete original order and each work's management actions.
    val featureLimit = (displayedBooks.size - visibleColumns).coerceIn(0, 4)
    val canFeature = recommended && !adultProfile && (featureLimit > 0 && featuredIds.isNotEmpty() || initialLoad)
    val choices = remember(canFeature, picks.isNotEmpty(), recentStage.isNotEmpty(), recommended, adultProfile) {
        buildList {
            if (canFeature) add(DiscoveryShelf.TODAY)
            if (recommended && !adultProfile) {
                if (picks.isNotEmpty()) add(DiscoveryShelf.PICKS)
                if (recentStage.isNotEmpty()) add(DiscoveryShelf.READING)
                add(DiscoveryShelf.CATALOG)
            }
        }
    }
    val shelf = requestedShelf.takeIf { it in choices }
        ?: if (canFeature || aggregateAdult) DiscoveryShelf.TODAY else DiscoveryShelf.CATALOG
    val personal = shelf == DiscoveryShelf.PICKS
    val resuming = shelf == DiscoveryShelf.READING
    // During hydration an unavailable shelf may reappear. Keep its requested selection until
    // the user chooses a different one, and keep each shelf's page independent of the others.
    var pickedId by place.picked
    var readingId by place.reading
    var pickPage by place.batch
    val pageCount = ((picks.size + 3) / 4).coerceAtLeast(1)
    val currentPickPage = pickPage.coerceIn(0, pageCount - 1)
    val featured = when {
        shelf == DiscoveryShelf.CATALOG -> emptyList()
        resuming -> recentStage
        personal -> remember(picks, currentPickPage) {
            picks.subList(4 * currentPickPage, minOf(picks.size, 4 * (currentPickPage + 1))).map { it.book }
        }
        !recommended -> emptyList()
        adultProfile -> remember(displayedBooks, aggregateAdult, featureLimit) {
            if (aggregateAdult) displayedBooks.asSequence().filter { it.coverUrl.isNotBlank() }
                .distinctBy(Manga::id).take(featureLimit).toList() else emptyList()
        }
        else -> remember(state.items, featuredIds, featureLimit) {
            val missing = featuredIds.toMutableSet()
            val found = mutableMapOf<String, Manga>()
            for (work in state.items) {
                if (missing.isEmpty()) break
                if (missing.remove(work.id)) found[work.id] = work
            }
            featuredIds.mapNotNull(found::get).take(featureLimit)
        }
    }
    val showFeatured = recommended && shelf != DiscoveryShelf.CATALOG && (!adultProfile || aggregateAdult) &&
        (featured.isNotEmpty() || state.loading)
    val showShelf = recommended && !adultProfile && (showFeatured || choices.size > 1)
    val catalogue = remember(displayedBooks, featured, showFeatured, resuming) {
        if (resuming || !showFeatured || featured.isEmpty()) displayedBooks
        else {
            val promoted = featured.mapTo(hashSetOf()) { it.sourceId to it.id }
            displayedBooks.filterNot { (it.sourceId to it.id) in promoted }
        }
    }
    // Do not feed placeholder or error rows into a returning catalogue's state.
    // Build its initial position from this layout, without scrolling through new
    // rows or telling the prefetcher a user requested the following page.
    val hasRefreshNotice = state.items.isNotEmpty() && state.error != null && state.failedPage == 0
    val grid = if (state.items.isEmpty()) remember(place) { LazyGridState() } else {
        val retained = remember(place) {
            val head = (if (sourceHeader != null) 1 else 0) + (if (showShelf) 1 else 0) +
                (if (!ranking || indexed) 1 else 0) + (if (hasRefreshNotice) 1 else 0)
            val restored = place.book?.let { book ->
                if (adultProfile && ranking) {
                    var preceding = 0
                    var result: Int? = null
                    for (group in booksBySource.values) {
                        if (aggregateAdult) preceding++
                        val index = group.indexOfFirst { it.id == book }
                        if (index >= 0) {
                            result = head + preceding + index
                            break
                        }
                        preceding += group.size
                    }
                    result
                } else catalogue.indexOfFirst { it.id == book }.takeIf { it >= 0 }?.plus(head)
            }
            LazyGridState(restored ?: place.index, place.offset)
        }
        DisposableEffect(place, retained) {
            place.visible = retained
            onDispose { place.detach(retained) }
        }
        retained
    }
    LaunchedEffect(active, grid) { if (!active) grid.stopScroll() }
    val heroVisible by remember(grid, adultProfile) {
        val key = if (adultProfile) "section" else "hero"
        derivedStateOf { grid.layoutInfo.visibleItemsInfo.any { it.key == key } }
    }
    val pull = rememberBottomPullLoadState(
        key = paneKey,
        enabled = !desktop && active && state.items.isNotEmpty() && state.hasMore && !state.loading &&
            !state.refreshing && state.error == null,
        loading = state.loadingMore,
        canScrollForward = { grid.canScrollForward },
        onLoadMore = onMore,
    )
    BrowseCoverWarmup(catalogue, repository, active && !layoutPresent && !adultProfile, grid, visibleColumns)
    val preferredWidth = when {
        indexed -> maxWidth
        ranking || desktop && columns == 1 -> MangaLayout.ListWidth
        desktop && columns > 1 -> 240.dp * fontScale * visibleColumns +
            gap * (visibleColumns - 1) + sidePadding * 2
        else -> maxWidth
    }
    val inset = sidePadding + ((maxWidth - preferredWidth) / 2f).coerceAtLeast(0.dp)
    val supportsArtworkStage = platformKind == PlatformKind.ANDROID || desktop
    val artworkStage = showFeatured && !resuming && !adultProfile && supportsArtworkStage
    LaunchedEffect(artworkStage, active, heroVisible) { onArtworkVisibility(artworkStage && active && heroVisible) }
    // Only the combined adult feed already has an editorial selection. Reuse it
    // in its current section and keep its frame while the first covers load.
    val embeddedArtworkStage = supportsArtworkStage && adultProfile && aggregateAdult && showFeatured
    val stackedReason = personal && choices.size > 1 && maxWidth - inset * 2 < 768.dp * fontScale
    val shelfHeight = if (choices.size > 1) maxOf(44.dp, 18.dp * fontScale + 16.dp) else 0.dp
    val reasonHeight = if (stackedReason) maxOf(44.dp, 40.dp * fontScale) else 0.dp
    val stageWindow = MangaWindowSize(maxWidth,
        (maxHeight - topPadding - shelfHeight - reasonHeight).coerceAtLeast(1.dp), fontScale)
    val selection = when (shelf) {
        DiscoveryShelf.CATALOG -> null
        DiscoveryShelf.TODAY -> place.featured.value
        DiscoveryShelf.PICKS -> pickedId
        DiscoveryShelf.READING -> readingId
    }
    val selectedFeature = featured.firstOrNull { it.id == selection } ?: featured.firstOrNull()
    val onSelectFeatured: (String) -> Unit = { id ->
        if (active && !layoutPresent && featured.any { it.id == id }) place.featured.value = id
    }
    val selectFeature: (String) -> Unit = { id ->
        if (active && !layoutPresent && id != selectedFeature?.id && featured.any { it.id == id }) {
            when (shelf) {
                DiscoveryShelf.CATALOG -> Unit
                DiscoveryShelf.TODAY -> onSelectFeatured(id)
                DiscoveryShelf.PICKS -> pickedId = id
                DiscoveryShelf.READING -> readingId = id
            }
        }
    }
    val phoneStage = !desktop && (stageWindow.width < 600.dp || stageWindow.height < 480.dp)
    val selectedProgress = selectedFeature?.let { progressIndex[it.sourceId to it.id] }
    if (!desktop && !adultProfile && prepareNextPage != null)
        PrepareDiscoveryPage(state, grid, active && !layoutPresent, prepareNextPage, catalogue)
    val bookTail = if (desktop && !adultProfile) remember(catalogue) { browsePageTail(catalogue, Manga::id) }
        else emptyMap()
    if (desktop) DesktopBrowsePagination(state, enabled = active && !layoutPresent,
        nearEnd = { count ->
            val info = grid.layoutInfo
            val chromeItems = 1 + (if (ranking && !indexed) 0 else 1) + (if (showShelf) 1 else 0) +
                (if (sourceHeader == null) 0 else 1) +
                (if (ranking && aggregateAdult) booksBySource.size else 0)
            if (!adultProfile) !grid.lastScrolledBackward && (grid.lastScrolledForward || !grid.canScrollForward) &&
                info.nearBrowsePage(bookTail) { it == "browse-book" || it == "ranking-book" }
            else info.totalItemsCount == count - (displayedBooks.size - catalogue.size) + chromeItems &&
                (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >=
                    info.totalItemsCount - visibleColumns * 2 - 1
        }, onMore = onMore)
    val sectionWidth = (maxWidth - inset * 2).coerceAtLeast(0.dp)
    val cellWidth = (sectionWidth - gap * (visibleColumns - 1)) / visibleColumns
    val wideCards = desktop && !ranking && columns != 1 && cellWidth >= maxOf(292.dp, 112.dp + 122.dp * fontScale)
    val decodeSize = if (desktop && !ranking && columns != 1) LocalDensity.current.coverDecodeSize(
        if (wideCards) 96.dp else cellWidth, if (wideCards) 96f / 140f else 2f / 3f) else null
    // The two utility triggers keep the same width as cache state changes.
    // Pull-to-refresh remains available throughout the compact touch layout.
    val combineRefresh = !indexed && sectionWidth < 196.dp + 138.dp * fontScale
    val showCategoryLabel = indexed || androidManga &&
        sectionWidth >= (if (combineRefresh) 134.dp else 178.dp) + 126.dp * fontScale
    // Put the larger gap below each book's caption, keeping the section heading close to its first row.
    val afterCover = when {
        ranking || columns == 1 -> 0.dp
        desktop -> 18.dp
        visibleColumns >= 4 -> 8.dp
        else -> 12.dp
    }
    val sectionOrder = if (showFeatured) 3 else 0
    val sectionControls: @Composable () -> Unit = {
        val colors = MaterialTheme.colorScheme
        val access = LocalPlatformAccessibilityPreferences.current
        val title = when {
            state.mode == DiscoveryMode.LATEST -> "最近更新"
            adultProfile -> if (mixedSources) "多站作品" else "作品"
            resuming -> "为你发现"
            showFeatured && catalogue.isEmpty() -> "全部已展示"
            showFeatured -> "继续浏览"
            shelf == DiscoveryShelf.CATALOG && choices.size > 1 -> "全部作品"
            else -> "为你发现"
        }
        val provider = state.items.firstOrNull()?.takeIf { aggregateAdult && !mixedSources }
        if (indexed) {
            val headingTop = when {
                !showFeatured -> 7.dp
                editorial -> 8.dp
                else -> 12.dp
            }
            Row(Modifier.fillMaxWidth().padding(top = headingTop, bottom = 9.dp)
                .sceneArrival(controlsClock, sectionOrder, 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (provider != null) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.semantics { heading() }, style = browseTitleStyle(19.sp, 26.sp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    MangaBrowseSource(provider, foreground = browseNoteColor())
                } else DiscoveryHeading(title, Modifier.weight(1f),
                    detail = if (catalogue.isEmpty()) null else "${catalogue.size} 部")
                if (onExplore != null) TextButton(onClick = onExplore, enabled = active,
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Outlined.Explore, null, Modifier.size(16.dp))
                    Text("分类与专题", Modifier.padding(start = 5.dp), style = MaterialTheme.typography.labelMedium)
                }
                DiscoveryLayoutControl(columns, visibleColumns, backdrop, active && !cachePopup, onColumnsChange,
                    showFullChoice = true, onPresenceChange = { layoutPopup = it })
                BrowseCacheStatus(state, backdrop, active && !layoutPopup, onPresenceChange = { cachePopup = it })
                DiscoveryRefresh(state, onRefresh, active && !layoutPresent)
            }
        } else Layout(modifier = Modifier.fillMaxWidth().sceneArrival(controlsClock, sectionOrder, 8.dp), content = {
            Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                Text(title, color = colors.onSurface, style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = if (desktop) 22.sp else 20.sp, lineHeight = if (desktop) 28.sp else 26.sp,
                    letterSpacing = (-.3f).sp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (provider != null) MangaBrowseSource(provider, foreground = browseNoteColor())
            }
            if (onExplore != null) {
                if (showCategoryLabel) {
                    TextButton(onClick = onExplore, enabled = active, modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.Outlined.Explore, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("分类", style = MaterialTheme.typography.labelMedium)
                    }
                } else MotionIconButton(onClick = onExplore, enabled = active,
                    modifier = Modifier.size(if (androidManga) 48.dp else 44.dp), tooltip = "分类与专题") {
                    Icon(Icons.Outlined.Explore, "分类与专题", Modifier.size(18.dp),
                        tint = if (access.increaseContrast) colors.onSurface else colors.primary)
                }
            }
            FlowRow(Modifier, itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End) {
                DiscoveryLayoutControl(columns, visibleColumns, backdrop, active && !cachePopup, onColumnsChange,
                    onPresenceChange = { layoutPopup = it })
                BrowseCacheStatus(state, backdrop, active && !layoutPopup,
                    onRefresh = onRefresh.takeIf { combineRefresh }, onPresenceChange = { cachePopup = it })
                if (!combineRefresh) DiscoveryRefresh(state, onRefresh, active && !layoutPresent)
            }
        }) { children, bounds ->
            val loose = bounds.copy(minWidth = 0, minHeight = 0)
            val category = if (onExplore != null) children[1].measure(loose) else null
            val titleGap = if (category != null) 4.dp.roundToPx() else 0
            val categoryWidth = (category?.width ?: 0) + titleGap
            val heading = children.first().measure(loose.copy(maxWidth = (bounds.maxWidth - categoryWidth).coerceAtLeast(0)))
            val actions = children.last().measure(loose)
            val stacked = heading.width + categoryWidth + 8.dp.roundToPx() + actions.width > bounds.maxWidth
            val titleHeight = maxOf(heading.height, category?.height ?: 0)
            val firstLine = if (stacked) titleHeight else maxOf(titleHeight, actions.height)
            layout(bounds.maxWidth, firstLine + if (stacked) actions.height else 0) {
                heading.placeRelative(0, (firstLine - heading.height) / 2)
                category?.let {
                    val x = minOf(heading.width + titleGap, bounds.maxWidth - it.width)
                    it.placeRelative(x, (firstLine - it.height) / 2)
                }
                actions.placeRelative(bounds.maxWidth - actions.width,
                    if (stacked) firstLine else (firstLine - actions.height) / 2)
            }
        }
    }
    val gallery: @Composable () -> Unit = {
        if (embeddedArtworkStage && phoneStage) {
            PhoneProfileHighlights(featured, selectedFeature, repository, stageWindow, inset,
                active = active && !layoutPresent, visible = heroVisible, onSelect = onSelectFeatured, onOpen = onOpen,
                onManage = onManage, scene = paneClock)
        } else if (embeddedArtworkStage) {
            DiscoverReadingArtwork(
                featured, selectedFeature, repository, stageWindow, inset, 0.dp,
                active = active && !layoutPresent, visible = heroVisible,
                onSelect = onSelectFeatured, onOpen = onOpen, onRatings = null,
                desktopActions = desktopActions, progress = null, onContinue = null, onManage = onManage, scene = paneClock,
            )
        } else if (showFeatured) FeaturedCarousel(featured, repository,
            active && heroVisible && canAutoAdvance && !layoutPresent,
            onOpen = onOpen, onRatings = onRatings.takeUnless { adultProfile }, loading = state.loading,
            showSource = adultProfile, desktopActions = desktopActions,
            viewportStill = !grid.isScrollInProgress)
    }
    val loadingLabel = if (ranking) "正在加载${state.period.label}" else "正在加载漫画"
    LazyVerticalGrid(
        columns = GridCells.Fixed(visibleColumns), state = grid,
        contentPadding = PaddingValues(start = inset, end = inset, top = topPadding,
            bottom = 32.dp + screenFitSceneInsets().asPaddingValues().calculateBottomPadding()),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(if (indexed && (ranking || columns == 1)) 0.dp
            else if (!ranking && columns == 1) 12.dp else 6.dp),
        modifier = Modifier.fillMaxSize().then(if (desktop) Modifier else Modifier.bottomPullLoad(pull))
            .then(if (initialLoad && (ranking || columns == 1 || coverPlaceholders)) Modifier.semantics {
                stateDescription = loadingLabel
                liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
            } else Modifier)
            .motionInputGate(active),
    ) {
        if (sourceHeader != null) item(span = { GridItemSpan(maxLineSpan) }, key = "source-controls",
            contentType = "source-controls") { sourceHeader() }
        if (showShelf) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "hero", contentType = "featured") {
                Column(Modifier.fillMaxWidth()) {
                    if (choices.size > 1) {
                        val allowChange = active && !layoutPresent
                        val labels = remember(choices) { choices.map(DiscoveryShelf::label) }
                        val controls: @Composable () -> Unit = {
                            CollectionTabs(labels, choices.indexOf(shelf).coerceAtLeast(0), { choice ->
                                if (allowChange) choices.getOrNull(choice)?.let { requestedShelf = it }
                            }, Modifier.widthIn(max = 108.dp * choices.size * fontScale).fillMaxWidth(), enabled = allowChange)
                        }
                        val note: @Composable () -> Unit = {
                            val caption = when {
                                personal -> picks.firstOrNull { it.book.id == selectedFeature?.id }?.reason
                                    ?: "根据本机书架与阅读记录推荐"
                                else -> ""
                            }
                            if (caption.isNotBlank()) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                dev.mangaflow.ui.motion.MotionSwap(caption, modifier = Modifier.weight(1f),
                                    scaleContent = false) { label ->
                                    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis)
                                }
                                if (personal && pageCount > 1) TextButton(enabled = allowChange, onClick = {
                                    pickedId = null
                                    pickPage = (currentPickPage + 1) % pageCount
                                }) { Text(mangaNumberText("换一批  ${currentPickPage + 1}/$pageCount")) }
                            }
                        }
                        if (stageWindow.width - inset * 2 >= 768.dp * fontScale) Row(
                            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                            Box(Modifier.width(108.dp * choices.size * fontScale)) { controls() }
                            Box(Modifier.weight(1f)) { note() }
                        } else Column(Modifier.fillMaxWidth()) {
                            controls()
                            note()
                        }
                    }
                    if (resuming && selectedProgress != null && unified != null && onContinue != null) {
                        MangaResumeStage(featured, selectedProgress, unified, active && !layoutPresent,
                            selectFeature, onContinue, onChapterHistory, onOpen, onManage, desktopActions)
                    } else if (showFeatured && androidManga && phoneStage) {
                        PhoneMangaHighlights(
                            featured, selectedFeature, repository, stageWindow, inset, 0.dp,
                            active = active && !layoutPresent, visible = heroVisible, history = progressIndex,
                            onSelect = selectFeature, onOpen = onOpen, onRatings = onRatings,
                            onContinue = onContinue, onManage = onManage, scene = paneClock,
                        )
                    } else if (artworkStage) {
                        DiscoverReadingArtwork(
                            featured, selectedFeature, repository, stageWindow, inset, 0.dp,
                            active = active && !layoutPresent, visible = heroVisible,
                            onSelect = selectFeature,
                            onOpen = onOpen, onRatings = onRatings, desktopActions = desktopActions,
                            progress = selectedProgress, onContinue = onContinue, onManage = onManage, scene = paneClock,
                        )
                    } else gallery()
                }
            }
        }
        if (!ranking)
            item(span = { GridItemSpan(maxLineSpan) }, key = "section", contentType = "section-control") {
                // Embedded selections stay with their source controls.
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (adultProfile) gallery()
                    sectionControls()
                    if (indexed && columns == 1) DesktopIndexLabels(
                        if (state.mode == DiscoveryMode.LATEST) "最新章节" else if (mixedSources) "正文来源" else "题材",
                        if (adultProfile) null else "热度与评分",
                        modifier = Modifier.sceneArrival(controlsClock, sectionOrder, 8.dp))
                }
            }
        if (indexed && ranking) item(span = { GridItemSpan(maxLineSpan) }, key = "section", contentType = "rank-heading") {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DiscoveryHeading(if (adultProfile) state.period.label else state.audience.label + " · " + state.period.label,
                    Modifier.padding(horizontal = 8.dp), detail = if (catalogue.isEmpty()) null else "${catalogue.size} 部")
                DesktopIndexLabels("最新章节", if (adultProfile) null else "热度与评分", rankGutter.coerceAtLeast(44.dp))
            }
        }
        if (hasRefreshNotice && state.error != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "refresh-error") {
                var expanded by remember(paneKey, state.error) { mutableStateOf(false) }
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).heightIn(min = 48.dp)
                            .clickable(enabled = active, role = Role.Button,
                                onClickLabel = if (expanded) "收起原因" else "查看原因") { expanded = !expanded },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.CloudOff, null, Modifier.size(16.dp), tint = muted)
                            Text("更新失败，已保留当前列表", Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall, color = muted)
                            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp).graphicsLayer {
                                rotationZ = if (expanded) 180f else 0f
                            }, tint = muted)
                        }
                        TextButton(onClick = onRetry, enabled = active) { Text("重试") }
                    }
                    RecoveryHint(active, request = state.reconnectRequest, onReconnect = onReconnect)
                    if (expanded) Text(state.error, style = MaterialTheme.typography.bodySmall, color = muted,
                        modifier = Modifier.padding(bottom = 8.dp))
                }
            }
        }
        if (initialLoad) {
            if (ranking || columns == 1) {
                items(4, key = { "loading-row:$it" }, contentType = { "list-placeholder" }) { index ->
                    val label = loadingLabel.takeIf { index == 0 && !showFeatured }
                    if (indexed) DesktopBrowsePlaceholder(if (ranking) rankGutter.coerceAtLeast(44.dp) else 0.dp,
                        !adultProfile, label)
                    else DiscoveryListPlaceholder(ranking, rankGutter, label)
                }
            } else if (coverPlaceholders) items(visibleColumns * 2,
                key = { "loading-cover:$it" }, contentType = { "cover-placeholder" }) {
                Box(Modifier.padding(bottom = afterCover)) {
                    if (wideCards) DesktopShelfPlaceholder()
                    else DiscoveryCoverPlaceholder(narrow = visibleColumns >= 4, showMetrics = !adultProfile,
                        showSource = aggregateAdult, showChapter = state.mode == DiscoveryMode.LATEST, desktopCatalogue = desktop)
                }
            }
            else if (!showFeatured) item(span = { GridItemSpan(maxLineSpan) }, key = "loading") {
                QuietLoading("正在翻开书页…")
            }
        } else if (state.items.isEmpty() && state.error != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "error") {
                when {
                    onRetrySourceFilters != null ->
                        EmptyMessage("暂时无法读取来源筛选", state.error, "重试", onRetrySourceFilters)
                    adultProfile && state.searchSources.isEmpty() && state.failedPage == null ->
                        EmptyMessage("来源尚未就绪", state.error,
                            action = onManageSources?.let { "选择来源" },
                            onAction = { onManageSources?.invoke() })
                    else -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        EmptyMessage("暂时没能加载", state.error, "重试", onRetry)
                        RecoveryHint(active, request = state.reconnectRequest, onReconnect = onReconnect)
                    }
                }
            }
        } else if (state.items.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                when {
                    state.loadingMore -> QuietLoading("正在继续加载…")
                    state.hasMore -> EmptyMessage("这一页暂无内容", "来源仍有后续页面，可以继续加载。", "继续加载", onMore)
                    adultProfile && ranking && state.searchSources.isEmpty() ->
                        EmptyMessage("当前范围没有可用榜单", "可切换榜单时段或选择其他来源。",
                            action = onManageSources?.let { "选择来源" }, onAction = { onManageSources?.invoke() })
                    ranking -> EmptyMessage("当前榜单没有条目", "可以切换时段或刷新当前榜单。", "刷新", onRefresh)
                    else -> EmptyMessage("暂时没有漫画", "来源暂时没有返回内容，可以稍后刷新。", "刷新", onRefresh)
                }
            }
        } else {
            if (ranking) {
                if (adultProfile) {
                    // Each native provider owns its own ordering. Never merge JM/Pica rank
                    // values or draw Copy heat metrics over either provider's list.
                    booksBySource.forEach { (source, sourceItems) ->
                        if (aggregateAdult) item(key = "rank-provider:$source", span = { GridItemSpan(maxLineSpan) }) {
                            val name = sourceItems.first().sourceName.ifBlank { sourceDisplayName(source) }
                            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                ChapterSourceLogo(source, name, Modifier.size(22.dp))
                                Text(name, Modifier.weight(1f).semantics { heading() }, style = browseTitleStyle(20.sp, 26.sp),
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(mangaNumberText("已载入 ${sourceItems.size} 部"), style = MaterialTheme.typography.labelMedium,
                                    color = browseNoteColor(), maxLines = 1)
                            }
                        }
                        itemsIndexed(sourceItems, key = { _, manga -> manga.id },
                            contentType = { _, _ -> "source-ranking-book" },
                            span = { _, _ -> GridItemSpan(maxLineSpan) }) { index, manga ->
                            Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null,
                                placementSpec = bookPlacement)) {
                                DesktopBrowseActions(if (desktop) desktopActions(manga) else emptyList(), active) {
                                    RankRow(manga.copy(rank = index + 1), repository, state.period, paneKey, rankGutter,
                                        showProvider = false, indexed = indexed, onRatings = { onRatings(manga) }, onClick = { onOpen(manga) })
                                }
                            }
                        }
                    }
                } else {
                    itemsIndexed(state.items, key = { _, manga -> manga.id }, contentType = { _, _ -> "ranking-book" },
                        span = { _, _ -> GridItemSpan(maxLineSpan) }) { index, manga ->
                        Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null,
                            placementSpec = bookPlacement)
                            .rankingRowEntrance(index - firstEntranceIndex)) {
                            DesktopBrowseActions(if (desktop) desktopActions(manga) else emptyList(), active) {
                                RankRow(manga, repository, state.period, paneKey, rankGutter,
                                    indexed = indexed, onRatings = { onRatings(manga) }, onClick = { onOpen(manga) })
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(catalogue, key = { _, work -> work.id },
                    contentType = { _, _ -> "browse-book" }) { slot, manga ->
                    Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null,
                        placementSpec = bookPlacement)
                        .mangaRowArrival(paneClock, slot, visibleColumns, sectionOrder + 1)
                        .padding(bottom = afterCover)) {
                        DesktopBrowseActions(if (desktop) desktopActions(manga) else emptyList(), active) {
                            Column(Modifier.fillMaxWidth()) {
                                MotionTabContent(selected = columns == 1, modifier = Modifier.fillMaxWidth(),
                                    contentKey = { it }, order = { 0 }, fillContent = false) { list ->
                                    val placement = "discovery-grid-$paneKey-" + if (list) "list" else "tile"
                                    if (list && indexed) DesktopBrowseIndexRow(manga, repository, placement,
                                        detail = {
                                            when {
                                                state.mode == DiscoveryMode.LATEST -> {
                                                    if (manga.latestChapter.isNotBlank()) BrowseChapterLine(manga.latestChapter)
                                                    else DesktopIndexNote("—")
                                                }
                                                mixedSources -> MangaBrowseSource(manga)
                                                else -> DesktopIndexNote(manga.tags.take(3).joinToString(" / ").ifBlank { "—" })
                                            }
                                        }, figure = if (adultProfile) null else ({
                                            MangaMetricBadges(manga, foreground = browseNoteColor(), compact = true,
                                                plain = true, showMore = true, onExpand = { onRatings(manga) })
                                        }), onLongClick = { onManage(manga) }) { onOpen(manga) }
                                    else if (!list && desktop) DesktopShelfCard(manga, repository, placement,
                                        wide = wideCards, narrow = visibleColumns >= 4, decodeSize = decodeSize,
                                        showChapter = state.mode == DiscoveryMode.LATEST, showSource = mixedSources,
                                        showMetrics = !adultProfile, saved = isFavorite(manga), onManage = { onManage(manga) },
                                        onRatings = { onRatings(manga) }, onOpen = { onOpen(manga) })
                                    else if (list) BrowseListRow(manga, repository,
                                        showChapter = state.mode == DiscoveryMode.LATEST, placement = placement,
                                        showSource = mixedSources, showMetrics = !adultProfile,
                                        onLongClick = { onManage(manga) }, onRatings = { onRatings(manga) }, onClick = { onOpen(manga) })
                                    else CoverTile(manga, repository, dense = true, narrow = visibleColumns >= 4,
                                        saved = androidManga && isFavorite(manga),
                                        showSource = mixedSources, showMetrics = !adultProfile,
                                        showChapter = state.mode == DiscoveryMode.LATEST, placement = placement,
                                        onLongClick = { onManage(manga) }, onRatings = { onRatings(manga) }) { onOpen(manga) }
                                }
                                val record = if (progressIndex.isEmpty()) null else progressIndex[manga.sourceId to manga.id]
                                if (record != null && onContinue != null) key(record) {
                                    DiscoveryContinueAction(record, active && !layoutPresent, columns == 1 || wideCards) {
                                        onContinue(record)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "more", contentType = "load-more") {
                if (state.error != null && state.failedPage == 0) Spacer(Modifier.height(12.dp))
                else if (state.error != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        RecoveryHint(active, request = state.reconnectRequest, onReconnect = onReconnect)
                        TextButton(onClick = onRetry, enabled = active) { Text("重试本页") }
                    }
                } else {
                    if (state.hasMore || state.loadingMore) Box(Modifier.fillMaxWidth().height(48.dp),
                        contentAlignment = Alignment.Center) {
                        if (desktop) {
                            if (state.loadingMore) CircularProgressIndicator(
                                Modifier.size(20.dp).semantics { contentDescription = "正在加载更多漫画" }, strokeWidth = 2.dp)
                            else TextButton(onClick = onMore, enabled = active && !state.loading && !state.refreshing) {
                                Text("加载更多")
                            }
                        } else Box(Modifier.semantics {
                            contentDescription = if (state.loadingMore) "正在加载" else if (pull.progress >= 1f)
                                "松手加载" else "上拉加载"
                        }) { BottomPullLoadIndicator(pull, Modifier.size(32.dp)) }
                    } else Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
    }
    }
}

private val BrowseListCoverHeight = 92.dp
private val SearchResultCoverHeight = 78.dp
private val SearchResultCoverFrame = Modifier.size(width = 54.dp, height = SearchResultCoverHeight)
private val BrowseRankCoverHeight = 98.dp
private val BrowseListCoverFrame = Modifier.size(width = 64.dp, height = BrowseListCoverHeight)
private val BrowseRankCoverFrame = Modifier.size(width = 68.dp, height = BrowseRankCoverHeight)
private val BrowseTileCoverFrame = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
private val BrowseTileCoverRadius = 12.dp
private val DesktopDenseCoverRadius = 4.dp
private val BrowseTileCaption = Modifier.fillMaxWidth().padding(start = 1.dp, end = 1.dp, top = 9.dp)
private val BrowseTileFootnote = Modifier.fillMaxWidth().padding(top = 3.dp)

@Composable
internal fun browseTitleStyle(size: TextUnit, leading: TextUnit, weight: FontWeight = FontWeight.SemiBold) =
    MaterialTheme.typography.titleMedium.copy(fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
        fontSize = size, lineHeight = leading, fontWeight = weight, letterSpacing = (-.15f).sp,
        lineBreak = LineBreak.Heading)

@Composable
private fun browseNoteColor(): Color {
    val colors = MaterialTheme.colorScheme
    return if (LocalPlatformAccessibilityPreferences.current.increaseContrast) colors.onSurface
        else lerp(colors.onSurface, colors.onSurfaceVariant, .76f)
}

@Composable
private fun BrowseChapterLine(chapter: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val ink = if (LocalPlatformAccessibilityPreferences.current.increaseContrast) colors.onSurface
        else lerp(colors.primary, colors.onSurface, .28f)
    Text(mangaNumberText(chapter), modifier, color = ink,
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun browseRankStyle() = mangaMetricValueStyle(14.sp, 20.sp).copy(
    fontWeight = FontWeight.Medium, letterSpacing = .4f.sp)

@Composable
private fun browseRankGutter(items: List<Manga>, booksBySource: Map<String, List<Manga>>): Dp {
    val digits = remember(items, booksBySource) {
        val largest = if (booksBySource.isNotEmpty()) booksBySource.values.maxOfOrNull { it.size }
            else items.maxOfOrNull { it.rank ?: 0 }
        (largest ?: 0).toString().length.coerceAtLeast(2)
    }
    val measurer = rememberTextMeasurer()
    val widthPx = measurer.measure("8".repeat(digits), browseRankStyle(), maxLines = 1).size.width
    return with(LocalDensity.current) { (widthPx.toDp() + 8.dp).coerceAtLeast(30.dp) }
}

/** Draw the waiting marks inside the same line boxes that will receive the actual text. */
private fun Modifier.placeholderLines(ink: Color, vararg fractions: Float): Modifier = fillMaxWidth().drawBehind {
    val line = size.height / fractions.size
    val stroke = minOf(6.dp.toPx(), line * .32f)
    fractions.forEachIndexed { index, fraction ->
        val width = size.width * fraction
        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
        drawRoundRect(ink, Offset(x, line * (index + .5f) - stroke / 2f),
            Size(width, stroke), CornerRadius(stroke / 2f))
    }
}

@Composable
private fun DiscoveryListPlaceholder(ranked: Boolean, rankGutter: Dp, loadingLabel: String?) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().padding(vertical = if (ranked) 6.dp else 0.dp).clearAndSetSemantics {},
        verticalAlignment = Alignment.Top) {
        if (ranked) Spacer(Modifier.width(rankGutter))
        Spacer((if (ranked) BrowseRankCoverFrame else BrowseListCoverFrame)
            .background(ink.copy(alpha = .07f), RoundedCornerShape(9.dp)))
        Column(Modifier.weight(1f).padding(start = 14.dp, end = if (platformKind == PlatformKind.DESKTOP) 44.dp else 0.dp)
            .heightIn(min = if (ranked) BrowseRankCoverHeight else BrowseListCoverHeight),
            verticalArrangement = Arrangement.SpaceBetween) {
            if (loadingLabel != null) Text(loadingLabel, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            else Text("", Modifier.placeholderLines(ink.copy(alpha = .075f), .74f, .46f),
                style = browseTitleStyle(17.sp, 23.sp), minLines = 2, maxLines = 2)
            Spacer(Modifier.height(22.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
                .placeholderLines(ink.copy(alpha = .045f), .34f))
        }
    }
}

@Composable
internal fun DiscoveryCoverPlaceholder(narrow: Boolean, showMetrics: Boolean, showSource: Boolean, showChapter: Boolean,
    desktopCatalogue: Boolean = false) {
    val ink = MaterialTheme.colorScheme.onSurface
    val detailInk = ink.copy(alpha = .045f)
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
        Spacer(BrowseTileCoverFrame.background(ink.copy(alpha = .055f),
            RoundedCornerShape(if (desktopCatalogue) DesktopDenseCoverRadius else BrowseTileCoverRadius)))
        if (desktopCatalogue) {
            DesktopCoverCaption(null, narrow, showChapter, showSource, showMetrics, compact = true)
            return@Column
        }
        Column(BrowseTileCaption) {
            CoverTileTitle(null, dense = true, narrow = narrow)
            if (showChapter) BrowseChapterLine("", Modifier.padding(top = 2.dp).placeholderLines(detailInk, .60f))
            if (showMetrics) Spacer(BrowseTileFootnote.height(22.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
                .placeholderLines(detailInk, .42f))
            else if (showSource) Text("", BrowseTileFootnote.heightIn(min = 18.dp).placeholderLines(detailInk, .50f),
                style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun DesktopBrowsePlaceholder(ordinalWidth: Dp, figures: Boolean, label: String?) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = .075f)
    DesktopIndexColumns(Modifier.clearAndSetSemantics {}.padding(vertical = 7.dp), ordinalWidth,
        work = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                Spacer(Modifier.size(43.dp, 60.dp).background(ink, RoundedCornerShape(5.dp)))
                Column(Modifier.weight(1f)) {
                    if (label != null) DesktopIndexNote(label)
                    else Spacer(Modifier.height(23.dp).placeholderLines(ink, .72f))
                    Spacer(Modifier.height(18.dp).placeholderLines(ink, .43f))
                }
            }
        }, detail = { Spacer(Modifier.height(18.dp).placeholderLines(ink, .52f)) },
        figure = if (figures) ({ Spacer(Modifier.height(18.dp).placeholderLines(ink, .36f)) }) else null)
}

@Composable
private fun DesktopShelfPlaceholder() {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = .075f)
    Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.size(96.dp, 140.dp).background(ink, RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f).height(140.dp).padding(end = 24.dp, top = 4.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween) {
            Spacer(Modifier.height(48.dp).placeholderLines(ink, .85f, .51f))
            Spacer(Modifier.height(20.dp).placeholderLines(ink, .46f))
        }
    }
}

/**
 * One automatic request per growing result set. A duplicate/empty page keeps the
 * explicit footer available instead of chaining requests while the viewport is unchanged.
 */
@Composable
private fun DesktopBrowsePagination(
    state: BrowseState,
    enabled: Boolean,
    nearEnd: (itemCount: Int) -> Boolean,
    onMore: () -> Unit,
) {
    val latestState by rememberUpdatedState(state)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestNearEnd by rememberUpdatedState(nearEnd)
    val latestMore by rememberUpdatedState(onMore)
    val contentKey = remember(state) { browseContentKey(state) }
    val latestContentKey by rememberUpdatedState(contentKey)
    // Federated search timestamps every completed source round, even if it added no work.
    val updatedPerRound = state.isFederatedSearch && !state.sourceScope.startsWith("scoped:")
    LaunchedEffect(contentKey, if (updatedPerRound) 0L else state.updatedAt) {
        var requestedCount = 0
        var firstPageAt = 0L
        snapshotFlow {
            val current = latestState
            val count = current.items.size
            val eligible = latestEnabled && latestContentKey == contentKey && count > 0 &&
                current.hasMore && !current.loading && !current.loadingMore && !current.refreshing &&
                current.error == null && current.failedPage == null && latestNearEnd(count)
            val first = if (updatedPerRound && current.page == 0) current.updatedAt else 0L
            first to when {
                updatedPerRound && (current.loading || current.refreshing) -> -1
                eligible -> count
                else -> 0
            }
        }.collect { (first, count) ->
            if (count < 0 || first != 0L && first != firstPageAt) requestedCount = 0
            if (first != 0L) firstPageAt = first
            if (count > requestedCount) {
                requestedCount = count
                latestMore()
            }
        }
    }
}

/** The existing work actions stay local to their book; mouse and keyboard share one menu. */
@Composable
internal fun DesktopBrowseActions(
    actions: List<DesktopMenuAction>,
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    if (platformKind != PlatformKind.DESKTOP || actions.isEmpty()) {
        content()
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    DesktopContextMenuArea(actions, enabled = enabled && !menuOpen) {
        Box(Modifier.fillMaxWidth()
            .hoverable(interactionSource = interaction, enabled = enabled)
            .onFocusChanged { focused = it.hasFocus }.focusGroup()) {
            content()
            if (enabled && (hovered || focused || menuOpen)) Box(Modifier.align(Alignment.TopEnd)) {
                DesktopMoreButton(actions, label = "漫画操作", onExpandedChange = { menuOpen = it })
            }
        }
    }
}

@Composable
private fun SearchResultPlaceholder(index: Boolean, adult: Boolean) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = .065f)
    val work: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Spacer(SearchResultCoverFrame.background(ink, RoundedCornerShape(5.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Spacer(Modifier.height(25.dp).placeholderLines(ink, .72f))
                Spacer(Modifier.height(18.dp).placeholderLines(ink, .41f))
            }
        }
    }
    val geometry = Modifier.fillMaxWidth().padding(vertical = 8.dp).clearAndSetSemantics {}
    if (index) DesktopIndexColumns(geometry, work = work,
        detail = { Spacer(Modifier.height(18.dp).placeholderLines(ink, .54f)) },
        figure = if (adult) null else ({ Spacer(Modifier.height(18.dp).placeholderLines(ink, .40f)) }))
    else Box(geometry.padding(start = 2.dp, end = 40.dp)) { work() }
}

@Composable
internal fun searchMatchText(value: String, term: String, accent: Color): AnnotatedString =
    remember(value, term, accent) {
        buildAnnotatedString {
            append(value)
            if (term.isNotEmpty()) {
                val style = SpanStyle(color = accent, fontWeight = FontWeight.Bold)
                // Source spelling and UTF-16 offsets belong to the displayed string.
                val parts = if (value.contains(term, ignoreCase = true)) listOf(term) else readingTerms(term).take(8)
                for (part in parts) {
                    var start = value.indexOf(part, ignoreCase = true)
                    while (start >= 0) {
                        val end = start + part.length
                        addStyle(style, start, end)
                        start = value.indexOf(part, startIndex = end, ignoreCase = true)
                    }
                }
            }
        }
    }

@Composable
private fun SearchResumeAction(record: ReadingProgress, active: Boolean, phone: Boolean,
    quietPhone: Boolean, backdrop: HazeState?, resumeSource: String?, onResume: () -> Unit) {
    val location = recentReadingLocation(record)
    val accessibleLocation = resumeSource?.let { "独立阅读记录，来源 $it，$location" } ?: location
    if (quietPhone) {
        CompactSearchResumeButton(accessibleLocation, record.manga.title, active, backdrop, onResume)
        return
    }
    if (phone) {
        Button(onClick = onResume, enabled = active, modifier = Modifier.heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) { contentDescription = "继续阅读${record.manga.title}，$accessibleLocation" },
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
            Text("续读", style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
        return
    }
    TextButton(onClick = onResume, enabled = active,
        modifier = Modifier.heightIn(min = 40.dp).semantics(mergeDescendants = true) {
            contentDescription = "继续阅读${record.manga.title}，$accessibleLocation"
        }, contentPadding = PaddingValues(horizontal = 3.dp, vertical = 4.dp)) {
        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
        Text("续读 · $location", style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SearchResultRow(manga: Manga, repository: MangaRepository, placement: String,
    horizontalInset: Dp = 6.dp, bodySources: List<Manga> = emptyList(),
    alignedSources: List<Manga> = emptyList(), tagSearch: Boolean = false,
    adultProfile: Boolean = false, onSource: ((List<Manga>) -> Unit)? = null,
    desktop: Boolean = false, index: Boolean = false, query: String = "", phone: Boolean = false,
    compactResult: Boolean = false, windowsSearchRow: Boolean = false, onRatings: (() -> Unit)? = null,
    phoneRecord: ReadingProgress? = null, resumeSource: String? = null,
    fullRowActions: Boolean = false, lastSelected: Boolean = false,
    resume: (@Composable () -> Unit)? = null, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val transition = LocalMangaCoverTransition.current
    val interaction = remember { MutableInteractionSource() }
    val target = modifier.fillMaxWidth()
        .catalogueRowFeedback(interaction, chosen = lastSelected)
        .then(if (lastSelected) Modifier.semantics { stateDescription = "上次选择" } else Modifier)
        .browseIntentWarmup(manga, repository, interaction)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "查看${manga.title}", onClick = {
                transition?.select?.invoke(MangaCoverKey(manga.id, placement))
                onOpen()
            })
        .motionPress(interaction, pressedScale = if (desktop) .996f else .985f)
    val secondary = browseNoteColor()
    val cover: @Composable () -> Unit = {
        MangaCover(manga, repository, (if (phone && !adultProfile) Modifier.size(72.dp, 104.dp)
            else if (phone) PhoneSearchCoverFrame else SearchResultCoverFrame)
            .mangaSharedCover(manga.id, placement)
            .desktopGlyphMotion(interaction, desktop, GlyphMotion.Cover)
            .mangaCoverCard(if (desktop) 5.dp else 8.dp, shadowRadius = if (desktop) 3.dp else 6.dp))
    }
    val accent = MaterialTheme.colorScheme.primary
    val term = query.trim().takeUnless { tagSearch }.orEmpty()
    val words = remember(term) { readingTerms(term).take(8) }
    val alias = remember(manga.title, manga.alternativeTitles, words) {
        val missing = words.filterNot { manga.title.contains(it, ignoreCase = true) }
        if (missing.isEmpty()) null else manga.alternativeTitles.firstOrNull { name ->
            missing.all { name.contains(it, ignoreCase = true) }
        } ?: manga.alternativeTitles.firstOrNull { name -> missing.any { name.contains(it, ignoreCase = true) } }
    }
    val authors = remember(manga.authors, manga.authorAliases, words, desktop) {
        val names = manga.authors.filter(String::isNotBlank).distinct()
        val match = if (words.isEmpty()) null else (names + manga.authorAliases).firstOrNull { name ->
            words.any { name.contains(it, ignoreCase = true) }
        }
        val shown = if (match == null) names else listOf(match) + (names - match)
        shown.take(if (desktop) 3 else 2).joinToString(" / ")
    }
    val identity: @Composable () -> Unit = {
        Text(searchMatchText(manga.title, term, accent),
            style = if (desktop && !compactResult) browseTitleStyle(18.sp, 24.sp) else browseTitleStyle(16.sp, 21.sp),
            color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (alias != null) Text(searchMatchText("又名 · $alias", term, accent), style = MaterialTheme.typography.bodySmall,
            color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (authors.isNotEmpty()) Text(searchMatchText(authors, term, accent), style = MaterialTheme.typography.bodySmall,
            color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!phone && resume != null) {
            if (resumeSource != null) Text("独立续读 · $resumeSource",
                color = secondary, style = MaterialTheme.typography.labelSmall, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            resume()
        }
    }
    if (desktop) {
        val sources: @Composable () -> Unit = {
            if (!index && adultProfile && bodySources.size <= 1) MangaBrowseSource(manga, foreground = secondary)
            else if (bodySources.isNotEmpty()) SearchSourceMarks(bodySources, Modifier.fillMaxWidth(), onSource,
                alignedSources, tagSearch, showNames = index || compactResult,
                labelEachSource = windowsSearchRow && !index)
            else if (index || compactResult || windowsSearchRow) MangaBrowseSource(manga, foreground = secondary)
        }
        val metrics: @Composable () -> Unit = {
            MangaMetricBadges(manga, foreground = secondary, compact = true, plain = true,
                maxScores = if (compactResult) 1 else 2, protectSearchHeat = windowsSearchRow, onExpand = onRatings)
        }
        val geometry = target.padding(vertical = 8.dp)
        if (index) DesktopIndexColumns(geometry, work = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (windowsSearchRow) 12.dp else 14.dp)) {
                cover()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (windowsSearchRow) 4.dp else 3.dp)) {
                    identity()
                }
            }
        }, detail = sources, figure = if (adultProfile) null else metrics)
        else if (windowsSearchRow) Row(geometry.padding(start = 8.dp, end = 40.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            cover()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { identity() }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    sources()
                    metrics()
                }
            }
        } else Row(geometry.padding(start = 8.dp, end = if (compactResult) 8.dp else 40.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            cover()
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            BoxWithConstraints(Modifier.weight(1f)) {
                val split = !adultProfile && bodySources.isNotEmpty() && maxWidth >= 228.dp * scale
                val sourceWidth = minOf(maxWidth * .43f, 132.dp * scale)
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    identity()
                    if (split) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.width(sourceWidth)) { sources() }
                        Box(Modifier.weight(1f)) { metrics() }
                    } else {
                        sources()
                        if (!adultProfile) metrics()
                    }
                }
            }
        }
        return
    }
    if (phone && !adultProfile) {
        CompactGlobalSearchRow(target.padding(horizontal = horizontalInset, vertical = 8.dp), identity = identity,
            cover = cover, progress = phoneRecord, resume = resume, resumeSource = resumeSource,
            metrics = { MangaMetricBadges(manga, foreground = secondary, compact = true,
                plain = true, showMore = false, wrapSearchValues = true) },
            sourceCount = (bodySources + alignedSources).distinctBy { it.sourceId }.size,
            sources = { PhoneSearchActions(manga, bodySources, alignedSources, tagSearch, onSource,
                resume = null, namedSearchSources = true) })
        return
    }
    if (phone) {
        val actions: @Composable () -> Unit = {
            PhoneSearchActions(manga, bodySources, alignedSources, tagSearch, onSource, resume)
        }
        Column(target.padding(horizontal = horizontalInset, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                cover()
                Column(Modifier.weight(1f).heightIn(min = PhoneSearchCoverHeight),
                    verticalArrangement = if (fullRowActions) Arrangement.Center else Arrangement.SpaceBetween) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        identity()
                        if (phoneRecord != null) Text(mangaNumberText(phoneRecord.phoneResumeLocation()),
                            style = MaterialTheme.typography.labelMedium, color = accent,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!adultProfile) MangaMetricBadges(manga, foreground = secondary, compact = true,
                            plain = true, showMore = false)
                    }
                    if (!fullRowActions) actions()
                }
            }
            if (fullRowActions) actions()
        }
        return
    }
    Row(target.padding(horizontal = horizontalInset, vertical = 7.dp), verticalAlignment = Alignment.Top) {
        cover()
        Column(Modifier.weight(1f).heightIn(min = SearchResultCoverHeight).padding(start = 13.dp,
            end = if (platformKind == PlatformKind.DESKTOP) 44.dp else 0.dp),
            verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { identity() }
            Column(Modifier.fillMaxWidth().padding(top = 3.dp)) {
                if (adultProfile && bodySources.size <= 1) MangaBrowseSource(manga, foreground = secondary)
                else SearchSourceMarks(bodySources, Modifier.fillMaxWidth(), onSource, alignedSources, tagSearch)
                if (!adultProfile) MangaMetricBadges(manga, foreground = secondary, compact = true,
                    plain = true, showMore = false)
            }
        }
    }
}

@Composable
private fun DiscoveryContinueAction(record: ReadingProgress, active: Boolean, roomy: Boolean, onClick: () -> Unit) {
    val page = detailReadingPage(record)
    val location = recentReadingLocation(record)
    val label = if (roomy) "续读 · $location" else if (page != null) "$page/${record.pageCount} 页" else "续读"
    val transition = LocalMangaCoverTransition.current
    TextButton(onClick = {
        if (active) {
            transition?.select?.invoke(null)
            onClick()
        }
    }, enabled = active, contentPadding = PaddingValues(horizontal = 4.dp),
        modifier = Modifier.heightIn(min = if (platformKind == PlatformKind.DESKTOP) 36.dp else 48.dp)
            .semantics(mergeDescendants = true) { contentDescription = "续读${record.manga.title}，$location" }) {
        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
        Text(mangaNumberText(label), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Sparse desktop column settings leave room for credits beside a bounded cover. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DesktopShelfCard(manga: Manga, repository: MangaRepository, placement: String,
    wide: Boolean, narrow: Boolean, decodeSize: IntSize?, showChapter: Boolean, showSource: Boolean,
    showMetrics: Boolean, saved: Boolean, onManage: () -> Unit, onRatings: () -> Unit, onOpen: () -> Unit) {
    val currentBook by rememberUpdatedState(manga)
    val currentSize by rememberUpdatedState(decodeSize)
    // The catalogue can put credits beside or below the same cover during a single window drag.
    val artwork = remember(repository, manga.sourceId, manga.id) {
        movableContentOf { frame: Modifier ->
            MangaCoverImage(currentBook, repository, frame, decodeSize = currentSize, canRetry = true)
        }
    }
    if (!wide) {
        CoverTile(manga, repository, dense = true, narrow = narrow, desktopCatalogue = true,
            showSource = showSource, showMetrics = showMetrics, showChapter = showChapter, placement = placement,
            onLongClick = onManage, onRatings = onRatings, artwork = artwork, saved = saved, onClick = onOpen)
        return
    }
    val interaction = remember(manga.id) { MutableInteractionSource() }
    val transition = LocalMangaCoverTransition.current
    val note = browseNoteColor()
    Row(Modifier.fillMaxWidth().catalogueRowFeedback(interaction)
        .browseIntentWarmup(manga, repository, interaction)
        .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "查看${manga.title}", onLongClickLabel = "漫画操作", onLongClick = onManage, onClick = {
                transition?.select?.invoke(MangaCoverKey(manga.id, placement))
                onOpen()
            }).motionPress(interaction, pressedScale = .993f),
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        artwork(Modifier.size(96.dp, 140.dp).mangaSharedCover(manga.id, placement).mangaCoverCard(8.dp))
        Column(Modifier.weight(1f).heightIn(min = 140.dp).padding(end = 16.dp, top = 4.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DesktopCardTitle(manga.title, saved, 18.sp, 24.sp, Modifier.padding(end = 24.dp))
                if (manga.authors.isNotEmpty()) DesktopIndexNote(manga.authors.take(3).joinToString(" / "))
                if (showChapter && manga.latestChapter.isNotBlank()) BrowseChapterLine(manga.latestChapter)
                else if (manga.tags.isNotEmpty()) DesktopIndexNote(manga.tags.take(3).joinToString(" · "))
            }
            if (showSource) MangaBrowseSource(manga, foreground = note)
            else if (showMetrics) MangaMetricBadges(manga, foreground = note, compact = true, plain = true, showMore = false)
        }
    }
}

@Composable
private fun BrowseListRow(
    manga: Manga,
    repository: MangaRepository,
    showChapter: Boolean,
    placement: String,
    showSource: Boolean = false,
    showMetrics: Boolean = true,
    onCoverReady: (() -> Unit)? = null,
    onLongClick: () -> Unit,
    onRatings: () -> Unit,
    onClick: () -> Unit,
) {
    val interaction = remember(manga.id) { MutableInteractionSource() }
    val transition = LocalMangaCoverTransition.current
    Row(Modifier.fillMaxWidth().catalogueRowFeedback(interaction)
        .browseIntentWarmup(manga, repository, interaction)
        .combinedClickable(interactionSource = interaction,
        indication = null, role = Role.Button, onClickLabel = "查看${manga.title}",
        onLongClickLabel = "漫画操作", onLongClick = onLongClick, onClick = {
            transition?.select?.invoke(MangaCoverKey(manga.id, placement))
            onClick()
        }).motionPress(interaction, pressedScale = .985f), verticalAlignment = Alignment.Top) {
        MangaCover(manga, repository, BrowseListCoverFrame
            .mangaSharedCover(manga.id, placement).mangaCoverCard(9.dp, shadowRadius = 7.dp), onReady = onCoverReady)
        val note = browseNoteColor()
        Column(Modifier.weight(1f).padding(start = 14.dp,
            end = if (platformKind == PlatformKind.DESKTOP) 44.dp else 0.dp).heightIn(min = BrowseListCoverHeight),
            verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(manga.title, style = browseTitleStyle(17.sp, 23.sp), color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (showChapter && manga.latestChapter.isNotBlank()) BrowseChapterLine(manga.latestChapter)
                if (manga.authors.isNotEmpty()) Text(manga.authors.take(2).joinToString(" / "),
                    style = MaterialTheme.typography.bodySmall, color = note, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (showSource) MangaBrowseSource(manga, Modifier.padding(top = 4.dp), foreground = note)
            else if (showMetrics) MangaMetricBadges(manga, Modifier.fillMaxWidth().padding(top = 4.dp),
                foreground = note, showMore = true, plain = true, onExpand = onRatings)
        }
    }
}

private enum class LayoutMenuSide { LEFT, RIGHT, ABOVE, BELOW }
private data class LayoutMenuPlacement(val side: LayoutMenuSide, val width: Int)

@Composable
internal fun DiscoveryLayoutControl(
    columns: Int,
    actualColumns: Int,
    backdrop: HazeState,
    enabled: Boolean,
    onChange: (Int) -> Unit,
    showFullChoice: Boolean = false,
    onPresenceChange: (Boolean) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var closeAfterChoice by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(enabled) { if (!enabled) { expanded = false; closeAfterChoice = null } }
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val motion = LocalMotionEnabled.current
    val desktop = platformKind == PlatformKind.DESKTOP
    val choices = remember(desktop, columns) {
        if (desktop) (listOf(0, 1, 2, 3, 4, 6, 8) + columns).distinct().sorted()
        else listOf(1, 2, 3, 4)
    }
    val labels = remember(choices) { choices.map { if (it == 0) "自动" else if (it == 1) "列表" else "${it}列" } }
    val selected = choices.indexOf(columns).coerceAtLeast(0)
    var displayedChoice by remember { mutableStateOf(columns) }
    LaunchedEffect(columns) { displayedChoice = columns }
    LaunchedEffect(closeAfterChoice, expanded, motion) {
        if (closeAfterChoice != null && expanded) {
            // The real layout changes on the tap. Only the folding chrome waits
            // one short beat, so the moving choice can arrive before it leaves.
            if (motion) delay(MangaMotion.Quick.toLong())
            expanded = false
            closeAfterChoice = null
        }
    }
    val presence = remember { MutableTransitionState(false) }
    presence.targetState = expanded && enabled
    val transition = rememberTransition(presence, label = "layout-choice-reveal")
    val reveal = transition.animateFloat(transitionSpec = {
        if (motion) tween(if (targetState) MangaMotion.SearchClip else MangaMotion.Enter,
            easing = if (targetState) MangaMotion.SearchEasing else MangaMotion.ExitEasing) else snap()
    }, label = "layout-choice-width") { if (it) 1f else 0f }
    val present = presence.currentState || presence.targetState || !presence.isIdle
    val reportPresence by rememberUpdatedState(onPresenceChange)
    SideEffect { reportPresence(present) }
    DisposableEffect(Unit) { onDispose { reportPresence(false) } }
    val cellWidth = 44.dp * density.fontScale.coerceIn(1f, 1.35f)
    val fullWidth = with(density) { (cellWidth * choices.size + 8.dp).roundToPx() }
    val hostWidth = LocalMangaWindow.current.width
    var placement by remember(hostWidth, fullWidth) { mutableStateOf<LayoutMenuPlacement?>(null) }
    val useMenu = hostWidth < cellWidth * choices.size + 32.dp || density.fontScale > 1.35f ||
        placement?.let { it.width < fullWidth } == true
    val position = remember(density, fullWidth) {
        val gap = with(density) { 4.dp.roundToPx() }
        val margin = with(density) { 12.dp.roundToPx() }
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val marginX = minOf(margin, ((windowSize.width - fullWidth) / 2).coerceAtLeast(0))
                val available = (windowSize.width - 2 * marginX).coerceAtLeast(1)
                val left = (anchorBounds.left - gap - marginX).coerceIn(0, available)
                val right = (windowSize.width - marginX - anchorBounds.right - gap).coerceIn(0, available)
                val ltr = layoutDirection == LayoutDirection.Ltr
                val start = if (ltr) left else right
                val end = if (ltr) right else left
                val below = windowSize.height - margin - anchorBounds.bottom - gap
                val above = anchorBounds.top - gap - margin
                // Use the space above or below the trigger before splitting any option.
                val side = if (maxOf(start, end) < fullWidth) {
                    if (below >= popupContentSize.height || below >= above) LayoutMenuSide.BELOW else LayoutMenuSide.ABOVE
                } else {
                    val preferStart = start >= fullWidth
                    if (preferStart == ltr) LayoutMenuSide.LEFT else LayoutMenuSide.RIGHT
                }
                val room = when (side) {
                    LayoutMenuSide.LEFT -> left
                    LayoutMenuSide.RIGHT -> right
                    else -> available
                }
                placement = LayoutMenuPlacement(side, minOf(fullWidth, room))
                val x = when (side) {
                    LayoutMenuSide.LEFT -> anchorBounds.left - gap - popupContentSize.width
                    LayoutMenuSide.RIGHT -> anchorBounds.right + gap
                    else -> anchorBounds.center.x - popupContentSize.width / 2
                }
                val y = when (side) {
                    LayoutMenuSide.BELOW -> anchorBounds.bottom + gap
                    LayoutMenuSide.ABOVE -> anchorBounds.top - gap - popupContentSize.height
                    else -> anchorBounds.center.y - popupContentSize.height / 2
                }
                val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
                val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
                val insetX = minOf(marginX, maxX / 2)
                val insetY = minOf(margin, maxY / 2)
                return IntOffset(x.coerceIn(insetX, maxX - insetX), y.coerceIn(insetY, maxY - insetY))
            }
        }
    }
    // Keep the trigger in its row while the choices unfold beside it.
    val triggerWidth = if (showFullChoice) 66.dp * density.fontScale.coerceAtLeast(1f) else 44.dp
    val triggerBounds = Modifier.width(triggerWidth).height(44.dp)
    Box(triggerBounds) {
        MotionIconButton(
            onClick = { closeAfterChoice = null; expanded = !expanded },
            modifier = triggerBounds.semantics {
                contentDescription = "浏览布局"
                stateDescription = labels[selected] + "，当前${actualColumns}列" +
                    if (expanded) "，已展开" else "，已收起"
            },
            enabled = enabled, tooltip = if (showFullChoice) "浏览布局" else null,
        ) {
            MotionTabContent(selected = columns to actualColumns, modifier = Modifier.width(triggerWidth - 2.dp).height(32.dp),
                contentKey = { it }, order = { it.first }, fillContent = false) { (preferred, actual) ->
                val colors = MaterialTheme.colorScheme
                val ink = if (LocalPlatformAccessibilityPreferences.current.increaseContrast) colors.onSurface
                    else if (expanded) colors.primary else colors.onSurfaceVariant
                val automatic = desktop && preferred == 0
                Row(Modifier.fillMaxSize().clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally)) {
                    Icon(if (preferred == 1) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                        null, Modifier.size(16.dp), tint = ink)
                    Text(if (showFullChoice) labels[choices.indexOf(preferred).coerceAtLeast(0)]
                        else if (automatic) "自" else actual.toString(), color = ink,
                        style = if (automatic) MaterialTheme.typography.labelMedium else mangaMetricValueStyle(),
                        maxLines = 1, softWrap = false)
                }
            }
        }
        if (useMenu) {
            val entries = choices.mapIndexed { index, choice ->
                ActionMenuEntry(labels[index], selected = choice == columns,
                    icon = if (choice == 1) Icons.Outlined.ViewList else Icons.Outlined.GridView) {
                    if (enabled && choice != columns) onChange(choice)
                }
            }
            AnchoredActionMenu(expanded && enabled, entries, { expanded = false }, backdrop = backdrop)
        } else if (present) Popup(popupPositionProvider = position,
            onDismissRequest = { closeAfterChoice = null; expanded = false },
            properties = PopupProperties(focusable = expanded && enabled)) {
            val bounds = placement
            val panelWidth = with(density) { (bounds?.width ?: fullWidth).toDp() }
            // Only the inner lens animates; the popup keeps its measured width for positioning.
            Box(Modifier.width(panelWidth).height(44.dp)) rail@{
                if (bounds == null) return@rail
                val horizontal = bounds.side == LayoutMenuSide.LEFT || bounds.side == LayoutMenuSide.RIGHT
                val opensToStart = (bounds.side == LayoutMenuSide.LEFT) == (direction == LayoutDirection.Ltr)
                val progress = reveal.value.coerceIn(0f, 1f)
                LiquidGlassSurface(backdrop,
                    Modifier.align(if (horizontal && opensToStart) Alignment.CenterEnd else Alignment.CenterStart)
                        .width(if (horizontal) (panelWidth * progress).coerceAtLeast(1.dp) else panelWidth).height(44.dp)
                        .motionInputGate(enabled && expanded && progress >= .85f)
                        .graphicsLayer {
                            alpha = progress
                            if (!horizontal) translationY = (if (bounds.side == LayoutMenuSide.BELOW) -4.dp.toPx()
                                else 4.dp.toPx()) * (1f - progress)
                            // Keep the soft shadow's outset visible throughout alpha < 1,
                            // rather than revealing it only after offscreen clipping ends.
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        },
                    cornerRadius = 22.dp, role = GlassSurfaceRole.CONTROL, softCard = true,
                    elevation = 16.dp * progress, materialExpansion = { progress }) {
                    Row(Modifier.layout { measurable, constraints ->
                        val railWidth = panelWidth.roundToPx()
                        val placeable = measurable.measure(constraints.copy(minWidth = railWidth, maxWidth = railWidth))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeable.placeRelative(if (horizontal && opensToStart) constraints.maxWidth - railWidth else 0, 0)
                        }
                    }.width(panelWidth).height(44.dp).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        MotionTabs(
                            selected = choices.indexOf(displayedChoice).coerceAtLeast(0),
                            labels = labels, role = Role.RadioButton,
                            modifier = Modifier.width(cellWidth * choices.size),
                            controlHeight = 44.dp, treatment = MotionTabTreatment.Soft,
                            fullWidthIndicator = true, indicatorHeight = 34.dp, indicatorCornerRadius = 17.dp,
                            indicator = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f),
                            onSelect = { index ->
                                val choice = choices[index]
                                displayedChoice = choice
                                if (choice != columns) onChange(choice)
                                if (!motion || choice == columns) {
                                    closeAfterChoice = null
                                    expanded = false
                                } else closeAfterChoice = choice
                            },
                            itemContent = { index, _, color ->
                                val choice = choices[index]
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.clearAndSetSemantics {}) {
                                    Icon(if (choice == 1) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                                        null, Modifier.size(17.dp), tint = color)
                                    if (choice != 1) Text(if (choice == 0) "自" else choice.toString(),
                                        color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                }
                            })

                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoveryRefresh(state: BrowseState, onRefresh: () -> Unit, active: Boolean = true) {
    val motion = LocalMotionEnabled.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(state.refreshing, motion, lifecycle, active) {
        if (!motion || !active) rotation.snapTo(0f)
        else if (state.refreshing) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    rotation.animateTo(360f, tween(1400, easing = LinearEasing))
                    rotation.snapTo(0f)
                }
            }
        } else if (rotation.value > 0f) {
            rotation.animateTo(360f, tween(380, easing = MangaMotion.EnterEasing))
            rotation.snapTo(0f)
        }
    }
    MotionIconButton(onClick = onRefresh, modifier = Modifier.size(44.dp), enabled = active && !state.loading && !state.loadingMore && !state.refreshing, tooltip = "刷新漫画") {
        Icon(Icons.Outlined.Refresh,
            if (state.refreshing) "正在刷新漫画" else if (state.updatedAt > 0) "刷新漫画，${browseUpdatedAt(state.updatedAt)}" else "刷新漫画",
            Modifier.size(19.dp).graphicsLayer { rotationZ = rotation.value },
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RankRow(manga: Manga, repository: MangaRepository, period: RankPeriod, listKey: String, rankGutter: Dp,
    modifier: Modifier = Modifier, showProvider: Boolean = true, indexed: Boolean = false,
    onRatings: () -> Unit, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val transition = LocalMangaCoverTransition.current
    val colors = MaterialTheme.colorScheme
    val heatLabel = when (period) {
        RankPeriod.DAY -> "日热"
        RankPeriod.WEEK -> "周热"
        RankPeriod.MONTH -> "月热"
        RankPeriod.TOTAL -> "总热"
    }
    if (indexed) {
        DesktopBrowseIndexRow(manga, repository, "ranking-$listKey",
            detail = {
                if (manga.latestChapter.isNotBlank()) BrowseChapterLine(manga.latestChapter)
                else DesktopIndexNote("—")
            }, figure = if (showProvider) ({
                if (manga.sourceId == "copy") RankingMetrics(manga, heatLabel = heatLabel, onExpand = onRatings)
                else MangaBrowseSource(manga)
            }) else null, ordinalWidth = rankGutter.coerceAtLeast(44.dp),
            ordinal = {
                val position = manga.rank
                Text(position?.toString()?.padStart(2, '0') ?: "—", style = browseRankStyle(),
                    color = if (position != null && position in 1..3) colors.primary else colors.onSurfaceVariant)
            }, onOpen = onClick)
        return
    }
    Row(modifier.fillMaxWidth().catalogueRowFeedback(interaction)
        .browseIntentWarmup(manga, repository, interaction)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "查看${manga.title}", onClick = {
            transition?.select?.invoke(MangaCoverKey(manga.id, "ranking-$listKey"))
            onClick()
        })
        .motionPress(interaction, pressedScale = .985f)
        .padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        val note = browseNoteColor()
        val rank = manga.rank
        val ordinalInk = if (rank != null && rank in 1..3 && !LocalPlatformAccessibilityPreferences.current.increaseContrast)
            lerp(colors.primary, colors.onSurface, .20f) else note
        Text(rank?.toString()?.padStart(2, '0') ?: "—", style = browseRankStyle(), color = ordinalInk,
            textAlign = TextAlign.End, maxLines = 1, softWrap = false,
            modifier = Modifier.width(rankGutter).padding(end = 8.dp).alignByBaseline())
        MangaCover(manga, repository, BrowseRankCoverFrame
            .mangaSharedCover(manga.id, "ranking-$listKey").mangaCoverCard(9.dp, shadowRadius = 7.dp))
        Column(Modifier.weight(1f).alignByBaseline().padding(start = 14.dp,
                end = if (platformKind == PlatformKind.DESKTOP) 44.dp else 0.dp).heightIn(min = BrowseRankCoverHeight),
            verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(manga.title, style = browseTitleStyle(17.sp, 23.sp), color = colors.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (manga.authors.isNotEmpty()) Text(manga.authors.take(2).joinToString(" / "),
                    style = MaterialTheme.typography.bodySmall, color = note, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (manga.sourceId == "copy") {
                RankingMetrics(manga, heatLabel = heatLabel, onExpand = onRatings)
            } else {
                Column(Modifier.padding(top = 7.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (manga.latestChapter.isNotBlank()) BrowseChapterLine(manga.latestChapter)
                    if (showProvider) MangaBrowseSource(manga, foreground = note)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ContinueRow(
    progress: ReadingProgress, repository: MangaRepository, onContinue: (ReadingProgress) -> Unit,
    onManage: (() -> Unit)? = null,
    onHistory: (() -> Unit)? = null,
    namedHistory: Boolean = false,
    prominent: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val note = browseNoteColor()
    val caption = progress.continueChapterCaption()
    val coverWidth = if (!prominent) 46.dp else if (LocalDensity.current.fontScale > 1.4f) 54.dp else 68.dp
    val featuredPaper = if (prominent) {
        val storedColor = remember(progress.manga.coverUrl) { FeaturedCoverColors.get(progress.manga.coverUrl) }
        val pigment = storedColor ?: colors.primary
        val nearCover = lerp(colors.surface, pigment, .12f)
        val paper = listOf(nearCover, colors.surfaceContainerLow)
        val tones = if (LocalLayoutDirection.current == LayoutDirection.Rtl) paper.reversed() else paper
        if (LocalPlatformAccessibilityPreferences.current.increaseContrast)
            Modifier.background(colors.surface, RoundedCornerShape(17.dp))
        else Modifier.background(androidx.compose.ui.graphics.Brush.horizontalGradient(tones), RoundedCornerShape(17.dp))
    } else Modifier
    Row(Modifier.fillMaxWidth()
        .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "继续阅读", onClick = { onContinue(progress) },
            onLongClickLabel = if (onManage != null) "管理阅读记录" else null,
            onLongClick = onManage)
        .motionPress(interaction, pressedScale = .985f).then(featuredPaper)
        .padding(horizontal = if (prominent) 10.dp else 0.dp, vertical = if (prominent) 10.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        MangaCover(progress.manga, repository, Modifier
            .size(coverWidth, coverWidth * 1.4f)
            .mangaCoverCard(if (prominent) 10.dp else 7.dp, shadowRadius = 6.dp))
        Column(Modifier.weight(1f).padding(start = if (prominent) 14.dp else 12.dp, end = 6.dp),
            verticalArrangement = Arrangement.spacedBy(if (prominent) 5.dp else 3.dp)) {
            Text(progress.manga.title, color = colors.onSurface,
                style = if (prominent) browseTitleStyle(20.sp, 25.sp) else browseTitleStyle(16.sp, 21.sp),
                maxLines = if (prominent) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (prominent) {
                if (caption.isNotBlank()) Text(caption,
                    color = note, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val page = if (progress.pageCount > 0) "${progress.pageIndex + 1}/${progress.pageCount} 页"
                    else "第 ${progress.pageIndex + 1} 页"
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(mangaNumberText(page), style = MaterialTheme.typography.labelSmall,
                        color = note, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    detailReadingFraction(progress)?.let { fraction ->
                        Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(colors.onSurface.copy(alpha = .08f))) {
                            Box(Modifier.fillMaxWidth(fraction).height(3.dp).background(colors.primary))
                        }
                    }
                }
            } else {
                Text(mangaNumberText(recentReadingLocation(progress, caption)), style = MaterialTheme.typography.bodySmall,
                    color = note, maxLines = 1, overflow = TextOverflow.Ellipsis)
                detailReadingFraction(progress)?.let { fraction ->
                    Box(Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp))
                        .background(colors.onSurface.copy(alpha = .07f))) {
                        Box(Modifier.fillMaxWidth(fraction).height(2.dp).background(colors.primary.copy(alpha = .72f)))
                    }
                }
            }
        }
        if (onHistory == null) Box(Modifier.size(if (prominent) 32.dp else 24.dp)
            .then(if (prominent) Modifier.background(colors.primaryContainer, RoundedCornerShape(50)) else Modifier),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(19.dp),
                tint = if (prominent) colors.onPrimaryContainer else note)
        }
        else MotionIconButton(onClick = onHistory, modifier = Modifier.size(44.dp),
            tooltip = if (namedHistory) "${progress.manga.title}的章节记录" else "章节阅读记录") {
            Icon(Icons.Outlined.History, "章节阅读记录", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CoverTile(
    manga: Manga,
    repository: MangaRepository,
    dense: Boolean = false,
    narrow: Boolean = false,
    modifier: Modifier = Modifier,
    showChapter: Boolean = false,
    placement: String? = null,
    onLongClick: (() -> Unit)? = null,
    onRatings: (() -> Unit)? = null,
    bodySources: List<Manga> = emptyList(),
    showSource: Boolean = false,
    showMetrics: Boolean = true,
    onCoverReady: (() -> Unit)? = null,
    desktopCatalogue: Boolean = false,
    artwork: (@Composable (Modifier) -> Unit)? = null,
    saved: Boolean = false,
    reserveTitle: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val transition = LocalMangaCoverTransition.current
    Column(modifier.browseIntentWarmup(manga, repository, interaction)
        .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "查看${manga.title}", onLongClickLabel = if (onLongClick != null) "漫画操作" else null,
            onLongClick = onLongClick, onClick = {
                if (placement != null) transition?.select?.invoke(MangaCoverKey(manga.id, placement))
                onClick()
            })
        .motionPress(interaction)) {
        val frame = BrowseTileCoverFrame
            .then(if (placement != null) Modifier.mangaSharedCover(manga.id, placement) else Modifier)
            .mangaCoverCard(when {
                desktopCatalogue && dense -> DesktopDenseCoverRadius
                desktopCatalogue -> 6.dp
                else -> BrowseTileCoverRadius
            }, shadowRadius = if (desktopCatalogue) 4.dp else if (narrow) 7.dp else 9.dp)
        if (artwork == null) MangaCoverImage(manga, repository, frame, decodeSize = null,
            onReady = onCoverReady, canRetry = true)
        else artwork(frame)
        if (desktopCatalogue) {
            DesktopCoverCaption(manga, narrow, showChapter, showSource, showMetrics, bodySources, onRatings,
                compact = dense, saved = saved, reserveTitle = reserveTitle)
            return@Column
        }
        Column(BrowseTileCaption) {
            val note = browseNoteColor()
            if (saved) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.weight(1f)) { CoverTileTitle(manga.title, dense, narrow) }
                Icon(Icons.Filled.Bookmark, "已在书架", Modifier.padding(top = 3.dp).size(14.dp),
                    tint = MaterialTheme.colorScheme.primary)
            } else CoverTileTitle(manga.title, dense, narrow)
            if (showChapter) {
                // Keep the figures on a common baseline even when one source omits a chapter.
                val chapter = manga.latestChapter
                val readingOrder = if (chapter.isBlank()) Modifier.clearAndSetSemantics {} else Modifier
                BrowseChapterLine(chapter, Modifier.padding(top = 2.dp).then(readingOrder))
            }
            SearchSourceMarks(bodySources, Modifier.fillMaxWidth())
            if (showSource) MangaBrowseSource(manga, BrowseTileFootnote, foreground = note)
            else if (showMetrics) MangaMetricBadges(manga, BrowseTileFootnote, foreground = note,
                compact = true, showMore = false, plain = true, onExpand = onRatings)
        }
    }
}

@Composable
internal fun DesktopCardTitle(
    title: String, saved: Boolean, size: TextUnit, leading: TextUnit, modifier: Modifier = Modifier,
    reserveTitle: Boolean = false,
) {
    val style = browseTitleStyle(size, leading)
    val colors = MaterialTheme.colorScheme
    if (!saved) {
        Text(title, modifier, style = style, color = colors.onSurface, minLines = if (reserveTitle) 2 else 1,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        return
    }
    // Align the bookmark to the first line even when a long title wraps. It is part
    // of the card's accessible state, not another button on top of the artwork.
    val lineHeight = with(LocalDensity.current) { leading.toDp() }
    val mark = (lineHeight * .72f).coerceIn(14.dp, 20.dp)
    Row(modifier.fillMaxWidth().semantics { stateDescription = "已在书架" },
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.weight(1f), style = style, color = colors.onSurface,
            minLines = if (reserveTitle) 2 else 1, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Filled.Bookmark, null, Modifier.padding(top = ((lineHeight - mark) / 2).coerceAtLeast(0.dp))
            .size(mark), tint = colors.primary)
    }
}

/** Reserve a common baseline only when a row of actions follows the caption. */
@Composable
private fun DesktopCoverCaption(
    manga: Manga?, narrow: Boolean, showChapter: Boolean, showSource: Boolean, showMetrics: Boolean,
    bodySources: List<Manga> = emptyList(), onRatings: (() -> Unit)? = null,
    compact: Boolean = false, saved: Boolean = false, reserveTitle: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val size = if (compact && narrow) 15.sp else if (compact || narrow) 16.sp else 18.sp
    val leading = if (compact && narrow) 20.sp else if (compact || narrow) 21.sp else 24.sp
    val note = browseNoteColor()
    val credits = remember(manga, showChapter) {
        if (manga == null) "" else listOfNotNull(
            manga.latestChapter.takeIf { showChapter && it.isNotBlank() },
            manga.authors.asSequence().filter(String::isNotBlank).distinct().take(2)
                .joinToString(" / ").takeIf(String::isNotEmpty),
        ).distinct().joinToString(" · ")
    }
    Column(Modifier.fillMaxWidth().padding(top = if (compact) 6.dp else 9.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 3.dp)) {
        if (manga == null) {
            Text("", Modifier.placeholderLines(colors.onSurface.copy(alpha = .075f), .82f, .50f),
                style = browseTitleStyle(size, leading), minLines = 2, maxLines = 2)
            Spacer(Modifier.height(17.dp * scale).placeholderLines(note.copy(alpha = .11f), .47f))
            if (showSource || showMetrics) Spacer(Modifier.height(22.dp * scale)
                .placeholderLines(note.copy(alpha = .09f), .37f))
        } else {
            DesktopCardTitle(manga.title, saved, size, leading, reserveTitle = reserveTitle)
            if (credits.isNotEmpty() || reserveTitle) Text(credits, style = MaterialTheme.typography.bodySmall, color = note,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (bodySources.isNotEmpty()) SearchSourceMarks(bodySources, Modifier.fillMaxWidth())
            if (showSource) {
                if (bodySources.none { it.sourceId == manga.sourceId }) MangaBrowseSource(manga, foreground = note)
            } else if (showMetrics) MangaMetricBadges(manga, foreground = note, compact = true,
                maxScores = 1, showMore = false, plain = true, onExpand = onRatings)
        }
    }
}

@Composable
private fun CoverTileTitle(title: String?, dense: Boolean, narrow: Boolean) {
    val placeholder = if (title == null) Modifier.placeholderLines(MaterialTheme.colorScheme.onSurface.copy(alpha = .075f),
        .84f, .54f) else Modifier
    val style = when {
        narrow -> browseTitleStyle(14.sp, 19.sp, FontWeight.Medium)
        dense -> browseTitleStyle(15.5f.sp, 21.sp)
        else -> browseTitleStyle(17.sp, 23.sp)
    }
    Text(title.orEmpty(), modifier = placeholder, style = style, color = MaterialTheme.colorScheme.onSurface,
        minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun MangaBrowseSource(manga: Manga, modifier: Modifier = Modifier,
    foreground: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val name = manga.sourceName.ifBlank { sourceDisplayName(manga.sourceId) }
    Row(modifier.heightIn(min = 18.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        ChapterSourceLogo(manga.sourceId, name, Modifier.size(13.dp), muted = true)
        Text(name, style = MaterialTheme.typography.labelSmall, color = foreground,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal val LocalMangaCoverFade = staticCompositionLocalOf { true }

@Composable
internal fun MangaCover(manga: Manga, repository: MangaRepository, modifier: Modifier,
    scale: ContentScale = MediaJacketScale, onReady: (() -> Unit)? = null) =
    MangaCover(manga, repository, modifier, decodeSize = null, scale = scale, onReady = onReady)

@Composable
internal fun MangaCover(manga: Manga, repository: MangaRepository, modifier: Modifier,
    decodeSize: IntSize?, scale: ContentScale = MediaJacketScale, onReady: (() -> Unit)? = null) =
    MangaCoverImage(manga, repository, modifier, decodeSize, scale, onReady, canRetry = false)

@Composable
private fun MangaCoverImage(manga: Manga, repository: MangaRepository, modifier: Modifier,
    decodeSize: IntSize?, scale: ContentScale = MediaJacketScale, onReady: (() -> Unit)? = null,
    canRetry: Boolean) {
    val context = LocalContext.current
    val desktop = platformKind == PlatformKind.DESKTOP
    val fade = !desktop && LocalMangaCoverFade.current && LocalMotionEnabled.current
    val identity = mangaCoverIdentity(manga, repository)
    val source = remember(manga.id) { dev.mangaflow.data.SourceKeys.decodeManga(manga.id).sourceId }
    val target = if (decodeSize != null) {
        var largest by remember(source, identity) { mutableStateOf<IntSize>(decodeSize) }
        val next = IntSize(maxOf(largest.width, decodeSize.width), maxOf(largest.height, decodeSize.height))
        if (next != largest) SideEffect { largest = next }
        next
    } else null
    val fit = scale === MediaJacketScale || scale == ContentScale.Fit
    var retry by remember(context, manga.id, source, identity) { mutableStateOf(0) }
    val retrySize = remember(source, identity, retry) { target }
    val request = remember(context, source, identity, fade, target, fit, retry) {
        identity.url.takeIf(String::isNotBlank)?.let { url ->
            val memoryKey = "manga-cover:" + identity.cacheKey
            ImageRequest.Builder(imagePlatformContext(context)).data(url)
                .sourceNetwork(source)
                .memoryCacheKey(memoryKey)
                .apply {
                    if (target != null) size(target.width, target.height)
                    if (fit) this.scale(DecodeScale.FIT)
                    // A user retry bypasses just the failed size. A subsequent resize can use the repaired disk image.
                    if (retry > 0 && target == retrySize) {
                        memoryCachePolicy(CachePolicy.WRITE_ONLY)
                        diskCachePolicy(CachePolicy.WRITE_ONLY)
                    } else placeholderMemoryCacheKey(memoryKey)
                }
                .diskCacheKey(identity.cacheKey)
                .httpHeaders(NetworkHeaders.Builder().apply {
                    identity.headers.forEach { (name, value) -> set(name, value) }
                }.build()).crossfade(if (fade) MangaMotion.Quick else 0).build()
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
        key(manga.id, source, identity, retry) {
            var displayed by remember { mutableStateOf<Painter?>(null) }
            var missing by remember { mutableStateOf(request == null) }
            var waiting by remember { mutableStateOf(request != null) }
            if (waiting) MediaCoverLoading()
            if (request != null) AsyncImage(model = request, contentDescription = null, contentScale = scale,
                modifier = Modifier.fillMaxSize(),
                transform = { state ->
                    when (state) {
                        is AsyncImagePainter.State.Loading -> displayed?.let { state.copy(painter = it) } ?: state
                        is AsyncImagePainter.State.Error -> displayed?.let { state.copy(painter = it) } ?: state
                        else -> state
                    }
                }, onState = { state ->
                    when (state) {
                        is AsyncImagePainter.State.Success -> {
                            val image = state.result.image
                            waiting = false
                            missing = !mediaCoverUsable(image.width, image.height)
                            if (!missing) {
                                if (desktop) displayed = state.painter
                                onReady?.invoke()
                            }
                        }
                        is AsyncImagePainter.State.Error -> {
                            waiting = false
                            missing = state.painter == null
                        }
                        else -> {
                            waiting = state.painter == null
                            missing = false
                        }
                    }
                })
            if (missing) {
                MediaCoverFallback(manga.title, MediaCoverSection.MANGA,
                    credit = manga.authors.firstOrNull(String::isNotBlank).orEmpty())
                if (request != null && canRetry) BoxWithConstraints(Modifier.matchParentSize()) {
                    if (maxWidth >= 86.dp && maxHeight >= 126.dp)
                        MediaCoverRetry(Modifier.align(Alignment.BottomEnd), title = manga.title) { retry++ }
                }
            }
        }
    }
}

@Composable
internal fun QuietLoading(message: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 34.dp)
        .semantics(mergeDescendants = true) { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(13.dp).clearAndSetSemantics { },
            color = MaterialTheme.colorScheme.primary, strokeWidth = 1.5.dp)
        Text(message, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun EmptyMessage(title: String, description: String, action: String? = null, onAction: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 36.dp),
        contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 360.dp).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface, textAlign = TextAlign.Center)
            Text(description, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            if (action != null) TextButton(onClick = onAction, modifier = Modifier.padding(top = 12.dp),
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                    containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) { Text(action) }
        }
    }
}

internal fun recentReadingLocation(progress: ReadingProgress, caption: String = progress.chapterTitle): String =
    caption.takeIf(String::isNotBlank)?.let { "$it · " }.orEmpty() +
        (detailReadingPage(progress)?.let { "$it/${progress.pageCount} 页" }
            ?: "第${progress.pageIndex.coerceAtLeast(0).toLong() + 1}页")

private fun browseUpdatedAt(timestamp: Long): String =
    "列表生成 / 保存于 " + formatInstantMillis(timestamp, "HH:mm")

/** LazyGrid keeps stable keys on its own. Handle only the case where a newly merged
 * group has replaced the first visible key. Keep the previous list for one merge only. */
private class MangaResultRows {
    private var previous: List<Manga> = emptyList()

    fun update(search: BrowseState, grid: LazyGridState, followStart: Boolean, active: Boolean) {
        if (search.items === previous) return
        val before = previous
        previous = search.items
        if (!active || before.isEmpty() || search.items.isEmpty() || grid.isScrollInProgress) return
        if (followStart) {
            grid.requestScrollToItem(0)
            return
        }
        if (!search.isFederatedSearch) return
        val first = grid.firstVisibleItemIndex
        val work = before.getOrNull(first) ?: return
        if (grid.layoutInfo.visibleItemsInfo.none { it.index == first && it.key == work.id } ||
            search.items.any { it.id == work.id }) return
        val target = search.items.indices.singleOrNull { i ->
            search.sourceMatches[search.items[i].id].orEmpty().any {
                it.id == work.id && it.sourceId == work.sourceId
            }
        } ?: return
        grid.requestScrollToItem(target, grid.firstVisibleItemScrollOffset)
    }
}

internal class MangaSearchVisit(val source: String, val id: String, val keyboard: Boolean) {
    fun matches(work: Manga) = work.sourceId == source && work.id == id
}

// Keep the query and its exact card outside the outgoing root. Only the visible query owns
// a grid, so its item provider, prefetch state and layout are released with the composition.
internal class MangaSearchPosition(
    var index: Int = 0, var offset: Int = 0, selection: String? = null, visit: MangaSearchVisit? = null,
) {
    val selected = mutableStateOf(selection)
    var visit by mutableStateOf(visit)
    var visible: LazyGridState? = null
    fun detach(grid: LazyGridState) {
        if (visible !== grid) return
        index = grid.firstVisibleItemIndex
        offset = grid.firstVisibleItemScrollOffset
        visible = null
    }
}

@Composable
internal fun rememberSearchPositions(inMemoryOnly: Boolean): LinkedHashMap<String, MangaSearchPosition> =
    if (inMemoryOnly) remember { LinkedHashMap() }
    else rememberSaveable(saver = SearchPositionsSaver) { LinkedHashMap() }

private val SearchPositionsSaver = listSaver<LinkedHashMap<String, MangaSearchPosition>, Any>(
    save = { positions -> positions.entries.flatMap { (key, p) ->
        listOf(key, p.visible?.firstVisibleItemIndex ?: p.index, p.visible?.firstVisibleItemScrollOffset ?: p.offset,
            p.selected.value.orEmpty(), p.visit?.source.orEmpty(), p.visit?.id.orEmpty(), p.visit?.keyboard ?: false)
    } },
    restore = { saved -> LinkedHashMap<String, MangaSearchPosition>().apply {
        saved.chunked(7).forEach { entry ->
            if (entry.size == 7 && entry[6] is Boolean) {
                val visit = (entry[5] as String).takeIf { it.isNotEmpty() }?.let {
                    MangaSearchVisit(entry[4] as String, it, entry[6] as Boolean)
                }
                put(entry[0] as String, MangaSearchPosition(entry[1] as Int, entry[2] as Int,
                    (entry[3] as String).ifEmpty { null }, visit))
            }
        }
    } },
)

/** A closed pane keeps only its coordinates and small identifiers. Retaining its
 * LazyGridState would also retain measured rows, prefetch handles and item providers. */
private class MangaBrowsePosition(
    private var savedIndex: Int = 0, private var savedOffset: Int = 0,
    initialShelf: DiscoveryShelf = DiscoveryShelf.TODAY, featuredId: String? = null,
    pickedId: String? = null, readingId: String? = null, pickPage: Int = 0,
) {
    var visible: LazyGridState? = null
    // Never write the observed book anchor to a bundle or to disk.
    var book: String? = null
        private set
    val index get() = visible?.firstVisibleItemIndex ?: savedIndex
    val offset get() = visible?.firstVisibleItemScrollOffset ?: savedOffset
    val shelf = mutableStateOf(initialShelf)
    val featured = mutableStateOf(featuredId)
    val picked = mutableStateOf(pickedId)
    val reading = mutableStateOf(readingId)
    val batch = mutableStateOf(pickPage)

    fun detach(grid: LazyGridState) {
        if (grid !== visible) return
        savedIndex = grid.firstVisibleItemIndex
        savedOffset = grid.firstVisibleItemScrollOffset
        val first = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.index == savedIndex }
        book = when (first?.contentType) {
            "browse-book", "ranking-book", "source-ranking-book" -> (first.key as? String)?.takeIf { it.length <= 512 }
            else -> null
        }
        visible = null
    }
}

private val BrowsePositionsSaver = listSaver<LinkedHashMap<String, MangaBrowsePosition>, Any>(
    save = { positions -> buildList {
        add(2)
        for ((key, state) in positions) {
            add(key)
            add(state.index)
            add(state.offset)
            add(state.shelf.value.name)
            add(state.featured.value.orEmpty())
            add(state.picked.value.orEmpty())
            add(state.reading.value.orEmpty())
            add(state.batch.value)
        }
    } },
    restore = { saved -> LinkedHashMap<String, MangaBrowsePosition>().apply {
        val extended = saved.firstOrNull() == 2
        val stride = if (extended) 8 else 3
        saved.drop(if (extended) 1 else 0).chunked(stride).takeLast(24).forEach { entry ->
            if (entry.size != stride) return@forEach
            val key = entry[0] as? String ?: return@forEach
            val index = (entry[1] as? Int)?.coerceAtLeast(0) ?: return@forEach
            val offset = (entry[2] as? Int)?.coerceAtLeast(0) ?: return@forEach
            fun id(slot: Int) = (entry.getOrNull(slot) as? String)?.takeIf { it.isNotEmpty() }
            val shelf = DiscoveryShelf.entries.firstOrNull { it.name == id(3) } ?: DiscoveryShelf.TODAY
            put(key, MangaBrowsePosition(index, offset, shelf, id(4), id(5), id(6),
                (entry.getOrNull(7) as? Int)?.coerceAtLeast(0) ?: 0))
        }
    } },
)
