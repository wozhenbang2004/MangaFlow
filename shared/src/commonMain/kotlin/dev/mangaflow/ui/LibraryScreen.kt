package dev.mangaflow.ui

import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material.icons.outlined.GridView
import dev.mangaflow.typography.MangaFontScene

import androidx.compose.foundation.layout.WindowInsetsSides

import androidx.compose.foundation.layout.windowInsetsPadding

import androidx.compose.foundation.layout.only

import androidx.compose.foundation.layout.asPaddingValues

import dev.mangaflow.ui.platform.*

import dev.mangaflow.platform.*

import androidx.compose.ui.graphics.Color
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import dev.mangaflow.ui.motion.MotionTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.mangaflow.LibraryOpenState
import dev.mangaflow.account.CopyShelfSyncState
import dev.mangaflow.account.AdultShelfSyncState
import dev.mangaflow.account.CopyShelfMetadata
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.Manga
import dev.mangaflow.data.UnifiedMangaRepository
import dev.mangaflow.data.sources.BodySourceInfo
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.storage.SavedResumeTarget
import dev.mangaflow.storage.LibraryStore
import dev.mangaflow.storage.PageCollection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.rememberTabLabelPixels
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.motion.paneChange
import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.motionFocusVisible
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.glass.mangaHazeSource
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun ShelfEntryLayout(
    journal: Boolean, coverWidth: Dp, modifier: Modifier,
    artwork: @Composable () -> Unit, description: @Composable () -> Unit,
) {
    if (journal) Row(modifier, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.width(coverWidth)) { artwork() }
        Box(Modifier.weight(1f)) { description() }
    } else Column(modifier) {
        artwork()
        description()
    }
}

private enum class LibraryToolDestination { FIND, MANAGE, HISTORY, COLLECTIONS, STATS, COPY_SYNC, ACCOUNT, PROGRESS_SYNC }
private enum class UnifiedShelfScope { LOCAL, COPY, SITE }
private const val RevisitFilter = 3
private const val PictureFilter = 4
private enum class LocalShelfOrder(val title: String, val short: String) {
    RECENT("最近阅读优先", "最近阅读"), ADDED("最近收藏优先", "最近收藏"), TITLE("按书名排序", "书名"),
    FEWEST("本章剩余页少的优先", "本章余页"), PICTURES("最近收藏画面优先", "最近藏图"),
    DAYS("阅读天数多的优先", "阅读天数"), PICKS("为你选 · 未读优先", "为你选")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    favorites: List<Manga>, history: List<ReadingProgress>,
    repository: UnifiedMangaRepository, libraryStore: LibraryStore, opening: LibraryOpenState?, active: Boolean,
    onOpen: (Manga) -> Unit, onDetails: (Manga) -> Unit,
    onContinue: (ReadingProgress) -> Unit, onOpenPageCollection: (PageCollection) -> Unit, onDiscover: () -> Unit,
    onRetryOpen: () -> Unit, onCancelOpen: () -> Unit,
    onOpenCopyShelfBook: (Manga) -> Unit, onRetryCopyShelfBook: (LibraryOpenState) -> Unit,
    onDismissCopyShelfBook: (LibraryOpenState) -> Unit,
    onRemoveFavorite: (LibraryStore.FavoriteRemoval) -> Boolean, onRemoveHistory: (LibraryStore.HistoryRemoval) -> Boolean,
    backdrop: HazeState, navigation: @Composable () -> Unit, toolbar: @Composable (@Composable () -> Unit) -> Unit,
    wallpaper: @Composable () -> Unit = {},
    backgroundInParent: Boolean = false,
    includedSourceIds: Set<String>? = null,
    excludedSourceIds: Set<String> = emptySet(),
    copySyncState: CopyShelfSyncState? = null,
    onCopySync: (() -> Unit)? = null,
    siteSyncStates: Map<String, AdultShelfSyncState> = emptyMap(),
    onSiteSync: ((String) -> Unit)? = null,
    onAdultProgressSync: (() -> Unit)? = null,
    onImportCopy: (() -> Unit)? = null,
    preferredResumeTargets: Map<String, SavedResumeTarget> = emptyMap(),
    cloudFavorites: List<Manga> = emptyList(),
    cloudMetadata: Map<String, CopyShelfMetadata> = emptyMap(),
    cloudLoading: Boolean = false,
    cloudHasMore: Boolean = false,
    cloudError: String? = null,
    cloudComplete: Boolean = true,
    cloudShowingCache: Boolean = false,
    cloudCachedOnlyIds: Set<String> = emptySet(),
    onAddCloudFavorite: ((Manga) -> Unit)? = null,
    onMoreCloudFavorites: (() -> Unit)? = null,
    onRefreshCloudFavorites: (() -> Unit)? = null,
    onOpenAccount: (() -> Unit)? = null,
    copyShelfAvailable: Boolean = true,
    adultProfile: Boolean = false,
    siteSources: List<BodySourceInfo> = emptyList(),
    siteAccountRevision: Int = 0,
    requestedSite: String? = null,
    onSiteRequestHandled: () -> Unit = {},
    onOpenSiteAccount: ((String) -> Unit)? = null,
    onAddSiteFavorite: ((Manga) -> Unit)? = null,
    desktopFindRequest: Int = 0,
) {
    fun sourceIncluded(sourceId: String): Boolean =
        (includedSourceIds == null || sourceId in includedSourceIds) && sourceId !in excludedSourceIds
    val scopedFavorites = remember(favorites, includedSourceIds, excludedSourceIds) {
        favorites.filter { sourceIncluded(it.sourceId) }
    }
    val scopedHistory = remember(history, includedSourceIds, excludedSourceIds) {
        history.filter { sourceIncluded(it.manga.sourceId) }
    }
    val shelfTitle = if (adultProfile) "成人书架" else "书架"
    val historyTitle = "最近阅读"
    val desktop = platformKind == PlatformKind.DESKTOP
    val androidManga = platformKind == PlatformKind.ANDROID && !adultProfile
    val ordinaryCovers = !adultProfile && (platformKind == PlatformKind.ANDROID || desktop)
    val density = LocalDensity.current
    val motion = LocalMotionEnabled.current
    val haptics = rememberFeelFeedback()
    val contentInsets = screenFitContentInsets().asPaddingValues()
    val topInset = contentInsets.calculateTopPadding()
    val bottomInset = contentInsets.calculateBottomPadding()
    var headerHeightPx by remember(density, topInset) { mutableIntStateOf(with(density) { (48.dp + topInset).roundToPx() }) }
    val headerPadding = with(density) { headerHeightPx.toDp() } + HeaderContentGap
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var scopeName by rememberSaveable { mutableStateOf(UnifiedShelfScope.LOCAL.name) }
    val siteSource = siteSources.firstOrNull { it.id == scopeName }
    val shelfScope = when {
        siteSource != null -> UnifiedShelfScope.SITE
        copyShelfAvailable && scopeName == UnifiedShelfScope.COPY.name -> UnifiedShelfScope.COPY
        else -> UnifiedShelfScope.LOCAL
    }
    val coverRoute = LocalMangaCoverTransition.current
    val coverPlacement = remember(adultProfile, shelfScope, siteSource?.id) {
        "library-" + (if (adultProfile) "private-" else "manga-") + (siteSource?.id ?: shelfScope.name)
    }
    val siteShelves = siteSources.associate { source -> key(source.id) {
        source.id to remember(source, repository, siteAccountRevision) { ProfileSiteShelf(source, repository) }
    } }
    val siteShelf = siteSource?.let { siteShelves[it.id] }
    val siteVisible = active && !showHistory && siteShelf != null
    val siteJobs = rememberCoroutineScope()
    var siteJob by remember(siteShelf) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(siteShelf, siteVisible) { onDispose { siteJob?.cancel() } }
    LaunchedEffect(siteShelf, siteVisible) { if (siteVisible) siteShelf?.activate() }
    fun runSiteAction(action: suspend ProfileSiteShelf.() -> Unit) {
        if (siteVisible && siteShelf != null && !siteShelf.busy && siteJob?.isActive != true) {
            siteJob = siteJobs.launch { siteShelf.action() }
        }
    }
    LaunchedEffect(requestedSite, siteSources, active) {
        if (active && requestedSite != null && siteSources.any { it.id == requestedSite }) {
            scopeName = requestedSite
            showHistory = false
            onSiteRequestHandled()
        }
    }
    var showCollections by rememberSaveable(adultProfile) { mutableStateOf(false) }
    var pictureBook by rememberSaveable(adultProfile) { mutableStateOf<String?>(null) }
    fun shelfWorkKey(book: Manga) = "${book.sourceId.length}:${book.sourceId}${book.id}"
    fun openPictures(book: Manga? = null) {
        pictureBook = book?.let(::shelfWorkKey)
        showCollections = true
    }
    var showStats by rememberSaveable { mutableStateOf(false) }
    var resumeRotationPaused by rememberSaveable(adultProfile) { mutableStateOf(false) }
    var desktopResumeLead by rememberSaveable(adultProfile) { mutableStateOf<String?>(null) }
    var libraryActionsOpen by remember { mutableStateOf(false) }
    var libraryActionsPresent by remember { mutableStateOf(false) }
    var pendingLibraryTool by remember { mutableStateOf<LibraryToolDestination?>(null) }
    val shelfOptions = remember(copyShelfAvailable, siteSources) { buildList {
        add(UnifiedShelfScope.LOCAL.name to "本机")
        if (copyShelfAvailable) add(UnifiedShelfScope.COPY.name to "拷贝")
        siteSources.forEach { add(it.id to it.name) }
    } }
    val shelfLabels = shelfOptions.map { it.second }
    val selectedShelfIndex = shelfOptions.indexOfFirst { it.first == scopeName }.coerceAtLeast(0)
    val hasShelfTabs = shelfOptions.size > 1
    val storedCollections by libraryStore.pageCollections.collectAsStateWithLifecycle()
    val collections = remember(storedCollections, includedSourceIds, excludedSourceIds) {
        storedCollections.filter { sourceIncluded(it.manga.sourceId) }
    }
    val picturesByWork = remember(collections) { collections.groupBy { shelfWorkKey(it.manga) } }
    val libraryReady by libraryStore.ready.collectAsStateWithLifecycle()
    var managedBook by remember { mutableStateOf<Pair<String, String>?>(null) }
    var chapterHistoryManga by remember { mutableStateOf<Manga?>(null) }
    val chapterPositions = rememberHistoryChapterPositions(libraryStore, adultProfile, includedSourceIds, excludedSourceIds)
    var draggedFavorite by remember { mutableStateOf<Manga?>(null) }
    var dragPoint by remember { mutableStateOf(Offset.Unspecified) }
    var trashBounds by remember { mutableStateOf<Rect?>(null) }
    fun ownsFavoriteDrag(manga: Manga): Boolean =
        draggedFavorite?.let { it.sourceId == manga.sourceId && it.id == manga.id } == true
    fun isTrashDrop(point: Offset, extraRadius: Float = 0f): Boolean {
        val bounds = trashBounds ?: return false
        if (point == Offset.Unspecified || bounds.isEmpty) return false
        val radius = minOf(bounds.width, bounds.height) / 2f + extraRadius
        return (point - bounds.center).getDistanceSquared() <= radius * radius
    }
    val trashArmed by remember { derivedStateOf { draggedFavorite != null && isTrashDrop(dragPoint) } }
    val trashColor by animateColorAsState(
        if (trashArmed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        tween(if (motion) MangaMotion.Quick else 0), label = "trash-target-color")
    val trashEmphasis = animateFloatAsState(if (trashArmed) 1.12f else 1f,
        if (motion) spring(MangaMotion.PressDamping, MangaMotion.PressStiffness) else androidx.compose.animation.core.snap(),
        label = "trash-target-press")
    val rim = with(density) { 7.dp.toPx() }
    val outsideRim by remember(rim) { derivedStateOf { !isTrashDrop(dragPoint, rim) } }
    var targetAnnounced by remember(draggedFavorite?.sourceId, draggedFavorite?.id) { mutableStateOf(false) }
    LaunchedEffect(trashArmed, outsideRim) {
        if (outsideRim) targetAnnounced = false
        else if (trashArmed && !targetAnnounced) {
            targetAnnounced = true
            haptics.perform(FeelEvent.Threshold)
        }
    }
    // The same saveable page owns search and its result position when returning from a book.
    var historyRange by rememberSaveable(adultProfile) { mutableIntStateOf(ReadingRange.ALL.ordinal) }
    var finding by rememberSaveable(adultProfile, scopeName, showHistory) { mutableStateOf(false) }
    var managing by remember(active, adultProfile, scopeName, showHistory, finding) { mutableStateOf(false) }
    var query by rememberSaveable(adultProfile, scopeName, showHistory) { mutableStateOf("") }
    var filter by rememberSaveable(adultProfile, scopeName, showHistory) { mutableIntStateOf(0) }
    val terms = remember(query) { if (query.isBlank()) emptyList() else readingTerms(query) }
    var focusFind by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun clearFilters() { query = ""; filter = 0 }
    fun closeFind() {
        keyboard?.hide()
        focusFind = false
        finding = false
        clearFilters()
    }
    fun openFind() {
        onCancelOpen()
        if (showHistory && !finding) filter = historyRange
        finding = true
        focusFind = true
    }
    var shelfRows by rememberSaveable(adultProfile) { mutableStateOf(false) }
    var revisitKey by rememberSaveable(adultProfile) { mutableStateOf<String?>(null) }
    var shelfFilter by rememberSaveable(adultProfile) { mutableIntStateOf(0) }
    var orderName by rememberSaveable(adultProfile) { mutableStateOf(LocalShelfOrder.RECENT.name) }
    val localOrder = LocalShelfOrder.entries.firstOrNull { it.name == orderName } ?: LocalShelfOrder.RECENT
    val localBooksPosition = key(localOrder) { rememberLazyGridState() }
    val copyBooksPosition = rememberLazyGridState()
    val siteBookPositions = siteSources.associate { source -> key(source.id) {
        source.id to rememberLazyGridState()
    } }
    val siteBooksPosition = siteSource?.let { siteBookPositions[it.id] }
    val browsePosition = when (shelfScope) {
        UnifiedShelfScope.LOCAL -> localBooksPosition
        UnifiedShelfScope.COPY -> copyBooksPosition
        UnifiedShelfScope.SITE -> siteBooksPosition ?: localBooksPosition
    }
    val readingPositions = List(ReadingRange.entries.size) { index ->
        key(adultProfile, index) { rememberLazyListState() }
    }
    val readingPosition = readingPositions[historyRange]
    val favoritesPosition = if (finding && !showHistory) key(terms, filter) { rememberLazyGridState() }
        else browsePosition
    val historyPosition = if (finding && showHistory) key(terms, filter) { rememberLazyListState() }
        else readingPosition
    // Keep filters, history switches and shared-cover returns on their existing transitions.
    val initialShelf = remember(adultProfile) { scopeName }
    val initialHistory = remember(adultProfile) { showHistory }
    val freshShelf = remember(adultProfile) {
        val atTop = if (showHistory) historyPosition.firstVisibleItemIndex == 0 && historyPosition.firstVisibleItemScrollOffset == 0
            else favoritesPosition.firstVisibleItemIndex == 0 && favoritesPosition.firstVisibleItemScrollOffset == 0
        atTop && !finding && coverRoute?.selected?.placement != coverPlacement
    }
    val scene = rememberSceneArrival(adultProfile, active && libraryReady && !finding && freshShelf &&
        initialHistory == showHistory && initialShelf == scopeName)
    val headerClock = if (remember(adultProfile) { libraryReady }) scene else null
    val selectedHistoryBook = List(ReadingRange.entries.size) { index ->
        key(adultProfile, index) { rememberSaveable { mutableStateOf<String?>(null) } }
    }[historyRange]
    var desktopHistoryBook by if (finding && showHistory) key(terms, filter) {
        rememberSaveable { mutableStateOf<String?>(null) }
    } else selectedHistoryBook
    LaunchedEffect(active, showHistory, favoritesPosition, historyPosition) {
        // Never suspend waiting for the first layout of a shelf that has never been shown.
        suspend fun stopIfHidden(position: androidx.compose.foundation.gestures.ScrollableState, visible: Boolean) {
            if ((!active || !visible) && position.isScrollInProgress) position.stopScroll()
        }
        stopIfHidden(localBooksPosition, !showHistory && favoritesPosition === localBooksPosition)
        stopIfHidden(copyBooksPosition, !showHistory && favoritesPosition === copyBooksPosition)
        for (position in siteBookPositions.values) {
            stopIfHidden(position, !showHistory && favoritesPosition === position)
        }
        for (position in readingPositions) stopIfHidden(position, showHistory && historyPosition === position)
        if (finding) {
            stopIfHidden(favoritesPosition, !showHistory)
            stopIfHidden(historyPosition, showHistory)
        }
    }
    val progressById = remember(scopedHistory) {
        val sources = mutableMapOf<String, MutableMap<String, ReadingProgress>>()
        for (record in scopedHistory) {
            val entries = sources.getOrPut(record.manga.sourceId) { mutableMapOf() }
            val previous = entries[record.manga.id]
            if (previous == null || previous.updatedAt < record.updatedAt) entries[record.manga.id] = record
        }
        sources
    }
    val snackbar = remember { SnackbarHostState() }
    val removalScope = rememberCoroutineScope()
    fun removeSiteBook(book: Manga) {
        runSiteAction {
            remove(book)?.let { notice -> removalScope.launch { snackbar.showSnackbar(notice) } }
        }
    }
    var pendingFavorites by remember { mutableStateOf<Set<String>>(emptySet()) }
    val historyRemoval = rememberHistoryRemoval(libraryStore, snackbar)
    // Projection, not an import: cloud-only titles remain remote and never gain local delete authority.
    // Same title is not proof of the same work. Only identical source-qualified IDs collapse.
    val localBooks = remember(scopedFavorites, pendingFavorites) {
        scopedFavorites.filterNot { it.id in pendingFavorites }.distinctBy { it.sourceId to it.id }
    }
    val localKeys = remember(localBooks) { localBooks.mapTo(mutableSetOf()) { it.sourceId to it.id } }
    val copyBooks = remember(cloudFavorites, includedSourceIds, excludedSourceIds) {
        cloudFavorites.filter { it.sourceId == "copy" && !SourceKeys.isEncoded(it.id) && sourceIncluded(it.sourceId) }
            .distinctBy { it.sourceId to it.id }
    }
    val cloudKeys = remember(copyBooks) { copyBooks.mapTo(mutableSetOf()) { it.sourceId to it.id } }
    val liveCloudKeys = remember(cloudKeys, cloudCachedOnlyIds) {
        if (cloudCachedOnlyIds.isEmpty()) cloudKeys
        else cloudKeys.filterNotTo(mutableSetOf()) { (_, id) -> id in cloudCachedOnlyIds }
    }
    // Kotlin's stable sort preserves the source order for ties. A cloud refresh must not
    // reconstruct and re-sort the local shelf, and reading progress cannot reorder Copy.
    fun resumeTarget(book: Manga) = preferredResumeTargets[book.id]?.takeIf {
        book.sourceId == "copy" && it.mangaId == book.id
    }
    fun savedProgress(book: Manga) = progressById[book.sourceId]?.get(book.id)
    fun canContinue(book: Manga) = resumeTarget(book) != null || savedProgress(book)?.chapterId?.isNotBlank() == true
    val addedAt = libraryStore.favoriteAddedTimes.collectAsStateWithLifecycle()
    val pictureTimes = if (localOrder == LocalShelfOrder.PICTURES) remember(picturesByWork) {
        picturesByWork.mapValues { (_, pages) -> pages.maxOf { it.savedAt } }
    } else emptyMap()
    val readingDays = if (localOrder == LocalShelfOrder.DAYS && shelfScope == UnifiedShelfScope.LOCAL) {
        val activity by libraryStore.readingActivity.collectAsStateWithLifecycle()
        val today = localToday()
        remember(activity, localKeys, today) {
            val validDates = mutableMapOf<String, Boolean>()
            buildMap<String, Int> {
                for (entry in activity) {
                    val book = entry.manga
                    if ((book.sourceId to book.id) !in localKeys) continue
                    val count = entry.days.count { (key, duration) ->
                        duration > 0L && validDates.getOrPut(key) {
                            runCatching { kotlinx.datetime.LocalDate.parse(key) }.getOrNull()
                                ?.let { it <= today && it.toString() == key } == true
                        }
                    }
                    if (count > 0) put(shelfWorkKey(book), count)
                }
            }
        }
    } else emptyMap()
    val suggestions = if (localOrder == LocalShelfOrder.PICKS && shelfScope == UnifiedShelfScope.LOCAL) {
        val pending = historyRemoval.pending.keys
        val result = remember(localBooks, scopedHistory, preferredResumeTargets, pending) {
            mutableStateOf<Map<String, Pair<Int, String>>>(emptyMap())
        }
        LaunchedEffect(result) {
            result.value = withContext(kotlinx.coroutines.Dispatchers.Default) {
                val historyIndex = scopedHistory.asSequence().filter {
                    it.chapterId.isNotBlank() && it.manga.id !in pending
                }.associateBy { it.manga.sourceId to it.manga.id }
                val eligible = localBooks.filter { it.id !in pending && resumeTarget(it) == null }
                readingPicks(eligible, historyIndex, shelf = true).mapIndexed { position, pick ->
                    shelfWorkKey(pick.book) to (position to pick.reason)
                }.toMap()
            }
        }
        result.value
    } else emptyMap()
    val localShelf by remember(localBooks, localOrder, pictureTimes, readingDays, suggestions,
        progressById.takeIf { localOrder == LocalShelfOrder.RECENT || localOrder == LocalShelfOrder.FEWEST || localOrder == LocalShelfOrder.PICKS },
        preferredResumeTargets.takeIf { localOrder == LocalShelfOrder.FEWEST || localOrder == LocalShelfOrder.PICKS }, addedAt) {
        derivedStateOf {
            when (localOrder) {
                LocalShelfOrder.PICKS -> localBooks.sortedBy { book ->
                    suggestions[shelfWorkKey(book)]?.first ?: if (canContinue(book)) Int.MAX_VALUE else Int.MAX_VALUE - 1
                }
                LocalShelfOrder.DAYS -> localBooks.sortedByDescending { readingDays[shelfWorkKey(it)] ?: 0 }
                LocalShelfOrder.PICTURES -> localBooks.sortedByDescending { pictureTimes[shelfWorkKey(it)] ?: -1L }
                LocalShelfOrder.TITLE -> localBooks.sortedWith { a, b -> a.title.compareTo(b.title, ignoreCase = true) }
                LocalShelfOrder.FEWEST -> localBooks.sortedWith(compareBy<Manga> { book ->
                    if (resumeTarget(book) != null) Int.MAX_VALUE
                    else savedProgress(book)?.remainingChapterPages()?.takeIf { it > 0 } ?: Int.MAX_VALUE
                }.thenByDescending { savedProgress(it)?.updatedAt ?: 0L })
                LocalShelfOrder.ADDED -> {
                    val times = addedAt.value
                    localBooks.sortedByDescending { times[it.id] ?: 0L }
                }
                LocalShelfOrder.RECENT -> {
                    val times = addedAt.value
                    localBooks.sortedWith(compareByDescending<Manga> { savedProgress(it)?.updatedAt ?: 0L }
                        .thenByDescending { times[it.id] ?: 0L })
                }
            }
        }
    }
    val copyShelf = remember(localBooks, copyBooks, cloudMetadata) {
        lazy(LazyThreadSafetyMode.NONE) {
            val shared = localBooks.filter { (it.sourceId to it.id) in cloudKeys }
            val remote = copyBooks.filterNot { (it.sourceId to it.id) in localKeys }
            (shared + remote).sortedWith(compareByDescending<Manga> { cloudMetadata[it.id]?.readAt ?: 0L }
                .thenBy { cloudMetadata[it.id]?.readOrder ?: Int.MAX_VALUE }
                .thenByDescending { cloudMetadata[it.id]?.joinedAt ?: 0L })
        }
    }
    val books = when (shelfScope) {
        UnifiedShelfScope.LOCAL -> localShelf
        UnifiedShelfScope.COPY -> copyShelf.value
        UnifiedShelfScope.SITE -> siteShelf?.books.orEmpty()
    }
    val records = remember(scopedHistory, historyRemoval.pending) {
        scopedHistory.filterNot { historyRemoval.pending[it.manga.id] == it }
    }
    val findAvailable = if (showHistory) records.isNotEmpty() else books.isNotEmpty()
    val findActive = active && libraryReady && !showCollections && !showStats && !libraryActionsOpen &&
        chapterHistoryManga == null && managedBook == null && draggedFavorite == null
    var handledFind by remember { mutableIntStateOf(desktopFindRequest) }
    LaunchedEffect(desktopFindRequest) {
        if (desktopFindRequest != handledFind) {
            handledFind = desktopFindRequest
            if (desktop && desktopFindRequest > 0 && findActive && (finding || findAvailable)) openFind()
        }
    }
    val findBooks = finding && !showHistory
    val findHistory = finding && showHistory
    // The shelf owns this movement so scrolling a card back into view never starts an animation.
    val filterDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val localBrowse = !findBooks && shelfScope == UnifiedShelfScope.LOCAL
    val ready = if (localBrowse) remember(books, progressById, preferredResumeTargets) {
        books.count(::canContinue)
    } else 0
    val revisit = if (localBrowse && ready > 0) {
        val today = localToday()
        remember(books, progressById, preferredResumeTargets, historyRemoval.pending, today) {
            val cutoff = today.minusDays(7)
            books.filter { book ->
                val record = savedProgress(book) ?: return@filter false
                book.id !in historyRemoval.pending && resumeTarget(book) == null &&
                    record.updatedAt > 0L && (record.remainingChapterPages() ?: 0) > 0 &&
                    localDateAt(record.updatedAt) <= cutoff
            }
        }
    } else emptyList()
    val illustrated = if (localBrowse && picturesByWork.isNotEmpty()) remember(books, picturesByWork) {
        books.filter { shelfWorkKey(it) in picturesByWork }
    } else emptyList()
    // Reading the last unread book or unpinning the last picture must not silently
    // switch the selected filter to "all" and then reapply it on a later update.
    val slices = remember(localBrowse, ready, books.size, revisit.size, illustrated.size, shelfFilter) {
        buildList {
            add(Triple(0, "全部", books.size))
            if (localBrowse && (ready in 1 until books.size || shelfFilter in 1..2)) {
                add(Triple(1, "可续读", ready))
                add(Triple(2, "从头读", books.size - ready))
            }
            if (localBrowse && (revisit.isNotEmpty() || shelfFilter == RevisitFilter))
                add(Triple(RevisitFilter, "回访", revisit.size))
            if (localBrowse && (illustrated.size in 1 until books.size || shelfFilter == PictureFilter))
                add(Triple(PictureFilter, "有藏图", illustrated.size))
        }
    }
    val showSlices = slices.size > 1
    val sliceIndex = slices.indexOfFirst { it.first == shelfFilter }.coerceAtLeast(0)
    val appliedFilter = if (findBooks) filter else slices[sliceIndex].first
    val revisiting = localBrowse && appliedFilter == RevisitFilter
    val targetFilter = appliedFilter.toFloat()
    val shelfMarker = key(adultProfile, scopeName, showHistory) {
        animateFloatAsState(targetFilter,
            if (motion && active) spring(MangaMotion.GestureDamping, MangaMotion.GestureStiffness)
            else androidx.compose.animation.core.snap(), label = "shelf-filter")
    }
    val shifting by remember(shelfMarker, targetFilter) {
        derivedStateOf { kotlin.math.abs(targetFilter - shelfMarker.value) > .001f }
    }
    val matchingBooks = if (findBooks) {
        rememberReadingMatches(books, terms, progressById, preferredResumeTargets, cloudMetadata, liveCloudKeys,
            keepPrevious = false) { book ->
            val preferred = resumeTarget(book)
            val saved = if (preferred == null) savedProgress(book) else null
            val cloud = if (preferred == null && saved?.chapterId.isNullOrBlank())
                cloudMetadata[book.id]?.takeIf { (book.sourceId to book.id) in liveCloudKeys } else null
            val chapterId = preferred?.chapterId ?: saved?.chapterId ?: cloud?.chapterId.orEmpty()
            val rawChapter = preferred?.chapterTitle ?: saved?.chapterTitle ?: cloud?.chapterTitle.orEmpty()
            val indexed = copyShelfChapterFindText(book, chapterId, rawChapter)
            // A legacy row without a chapter ID stays searchable, but does not hide the card's cloud label.
            val alias = if (saved != null && cloud != null)
                copyShelfCloudCaptionAlias(book, cloud.chapterId, cloud.chapterTitle) else null
            book.readingSearchText(if (alias != null && alias != indexed) "$indexed\n$alias" else indexed)
        }
    } else books
    val visibleFavorites = if (revisiting) revisit else if (localBrowse && appliedFilter == PictureFilter) illustrated
    else remember(matchingBooks, appliedFilter, progressById, preferredResumeTargets) {
        if (appliedFilter == 0) matchingBooks.orEmpty() else matchingBooks.orEmpty().filter { book ->
            canContinue(book) == (appliedFilter == 1)
        }
    }
    val matchingHistory = if (findHistory) rememberHistoryMatches(records, terms) else records
    val historyRanges = if (showHistory) rememberReadingRanges(matchingHistory.orEmpty(), localKeys) else null
    val visibleHistory = historyRanges?.rows?.get(if (findHistory) filter else historyRange) ?: records
    val offerHistoryRange = showHistory && !finding && (historyRange != 0 || historyRanges?.useful == true)
    val historyMenu = !desktop && offerHistoryRange
    val historyFilters = desktop && offerHistoryRange
    val preparingMatches = matchingBooks == null || matchingHistory == null
    val partial = !showHistory && (siteShelf?.nextPage != null ||
        shelfScope == UnifiedShelfScope.COPY && !cloudComplete)
    val copyNotice = copySyncState?.takeIf {
        it.owner != null && (it.differences.isNotEmpty() || it.favoritesError != null || it.progressError != null)
    }
    val importCopy = onImportCopy ?: onCopySync
    fun removeFavoriteWithUndo(manga: Manga): Boolean {
        if (!active || !sourceIncluded(manga.sourceId) || (manga.sourceId to manga.id) !in localKeys ||
            manga.id in pendingFavorites) return false
        val displayed = scopedFavorites.singleOrNull { it.id == manga.id && it.sourceId == manga.sourceId } ?: return false
        val removal = libraryStore.prepareFavoriteRemoval(displayed, addedAt.value[manga.id])
        if (removal == null) {
            removalScope.launch { snackbar.showSnackbar("收藏已更新，请重新选择") }
            return false
        }
        pendingFavorites = pendingFavorites + manga.id
        haptics.perform(FeelEvent.Confirm)
        snackbar.currentSnackbarData?.dismiss()
        removalScope.launch(start = CoroutineStart.UNDISPATCHED) {
            var undone = false
            try {
                undone = snackbar.showSnackbar(
                    if (liveCloudKeys.contains(manga.sourceId to manga.id)) "已移出本机 · 拷贝仍保留" else "已移出书架",
                    actionLabel = "撤销",
                    withDismissAction = true, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
                if (undone) haptics.perform(dev.mangaflow.ui.motion.FeelEvent.Undo)
            } finally {
                try {
                    if (!undone && !onRemoveFavorite(removal)) {
                        removalScope.launch { snackbar.showSnackbar("收藏已更新，已保留新记录") }
                    }
                } finally {
                    pendingFavorites = pendingFavorites - manga.id
                }
            }
        }
        return true
    }
    fun removeHistoryWithUndo(record: ReadingProgress) {
        if (active && showHistory && record in scopedHistory) historyRemoval.request(record, onRemoveHistory)
    }
    LaunchedEffect(active, showHistory, shelfScope) {
        if (!active) { libraryActionsOpen = false; pendingLibraryTool = null; focusFind = false }
        managedBook = null
        draggedFavorite = null
        dragPoint = Offset.Unspecified
        trashBounds = null
        if (!active) onCancelOpen()
    }
    val dismissInput = finding && platformKind == PlatformKind.ANDROID && keyboard != null && searchKeyboardVisible()
    BackHandler(findActive && opening == null && (finding || showHistory || managing)) {
        when {
            managing -> managing = false
            dismissInput -> keyboard?.hide()
            finding -> closeFind()
            else -> showHistory = false
        }
    }
    if (showCollections) PageCollectionsSheet(
        pictureBook?.let { picturesByWork[it].orEmpty() } ?: collections, repository,
        onOpen = { showCollections = false; onOpenPageCollection(it) },
        onRemove = { libraryStore.removePageCollection(it.key) },
        onDismiss = { showCollections = false })
    if (showStats && (!desktop || libraryReady)) {
        val readingActivity by libraryStore.readingActivity.collectAsStateWithLifecycle()
        val scopedActivity = remember(readingActivity, includedSourceIds, excludedSourceIds) {
            readingActivity.filter { sourceIncluded(it.manga.sourceId) }
        }
        ReadingStatsSheet(scopedActivity, repository,
            onDismiss = { showStats = false }, onOpenManga = { showStats = false; onOpen(it) })
    }
    chapterHistoryManga?.takeIf { sourceIncluded(it.sourceId) }?.let { manga ->
        ChapterHistorySheet(manga, libraryStore, onDismiss = { chapterHistoryManga = null }, onContinue = onContinue,
            chapterPosition = chapterPositions.forBook(manga))
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val headerScale = density.fontScale.coerceAtLeast(1f)
    // Reserve the same two trailing actions while the selected shelf hydrates.
    val menuReserve = if (navigation === EdgeHostedNavigation) 0.dp else 44.dp
    val shelfWidth = (maxWidth - 16.dp - menuReserve - 30.dp - 104.dp)
        .coerceIn(if (showHistory) 96.dp else 92.dp, if (adultProfile) 284.dp else 196.dp)
    val findInMenu = if (desktop) maxWidth < 300.dp else maxWidth - menuReserve - shelfWidth < 150.dp
    val directHistory = desktop && maxWidth >= 370.dp * headerScale
    val namedHistory = desktop && maxWidth >= 690.dp * headerScale
    val directStats = desktop && maxWidth >= 820.dp * headerScale
    val historyInset = 16.dp + ((maxWidth - if (desktop) 1040.dp else MangaLayout.ListWidth) / 2f).coerceAtLeast(0.dp)
    // A resize must not attach the sheet's chapter list state to a second viewport underneath it.
    val pinHistoryFilters = historyFilters && maxHeight - headerPadding - bottomInset > 330.dp
    val rangeHeight = if (pinHistoryFilters) maxOf(50.dp, with(density) { 14.sp.toDp() * 1.3f } + 22.dp) else 0.dp
    val splitHistory = desktop && chapterHistoryManga == null && maxWidth >= 720.dp * density.fontScale.coerceAtLeast(1f) &&
        maxHeight - headerPadding - rangeHeight - bottomInset > 300.dp && visibleHistory.isNotEmpty()
    managedBook?.let { owner ->
        LaunchedEffect(owner, showHistory, splitHistory, visibleHistory, visibleFavorites) {
            val hasAnchor = if (showHistory) !splitHistory && visibleHistory.any {
                it.manga.sourceId == owner.first && it.manga.id == owner.second
            } else visibleFavorites.any { it.sourceId == owner.first && it.id == owner.second }
            if (!hasAnchor && managedBook == owner) managedBook = null
        }
    }
    val collectionActive = active && libraryReady && !showCollections && !showStats && !libraryActionsOpen &&
        chapterHistoryManga == null && managedBook == null && opening?.loading != true
    val historyTabs: @Composable () -> Unit = {
        if (historyFilters && historyRanges != null) {
            ReadingRangeTabs(historyRanges, historyRange, collectionActive, Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                if (collectionActive && historyRange != it) {
                    onCancelOpen()
                    historyRange = it
                }
            }
        }
    }
    val warmCovers = collectionActive && ordinaryCovers && draggedFavorite == null
    val localizeCopyFirstChapter = androidManga || windowsPlatform && !adultProfile
    val copyFirstChapter = opening?.takeIf { localizeCopyFirstChapter && !showHistory &&
        shelfScope == UnifiedShelfScope.COPY && it.manga.sourceId == "copy" && sourceIncluded("copy") &&
        it.copyShelfFirstChapterAttempt != null }
    val shownCopyFirstChapter = copyFirstChapter?.takeIf { active }?.let { attempt ->
        key(attempt.copyShelfFirstChapterAttempt) {
            val busy = rememberDelayedBusy(attempt.loading)
            attempt.takeUnless { it.loading && !busy }
        }
    }
    val anchorKey = shownCopyFirstChapter?.let { "${it.manga.sourceId}:${it.manga.id}" }
    val safeTop = with(density) { headerPadding.roundToPx() }
    val safeBottom = with(density) { bottomInset.roundToPx() }
    val minCueWidth = with(density) { (96.dp * density.fontScale.coerceAtLeast(1f)).roundToPx() }
    // An offscreen/repositioned book must not take away the only Cancel/Retry action.
    val canAnchorOpening by remember(favoritesPosition, anchorKey, safeTop, safeBottom, minCueWidth,
        libraryReady, preparingMatches) {
        derivedStateOf {
            if (anchorKey == null || !libraryReady || preparingMatches) false
            else {
                val viewport = favoritesPosition.layoutInfo
                viewport.visibleItemsInfo.any {
                    it.key == anchorKey && it.size.width >= minCueWidth &&
                        it.offset.y >= viewport.viewportStartOffset + safeTop &&
                        it.offset.y + it.size.height <= viewport.viewportEndOffset - safeBottom
                }
            }
        }
    }
    Box(Modifier.fillMaxSize().mangaHazeSource(backdrop)
        .background(if (backgroundInParent) Color.Transparent else MaterialTheme.colorScheme.background)) {
        wallpaper()
        Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()
            .then(if (finding && !desktop) Modifier.imePadding() else Modifier)
            .dismissSearchKeyboardOnScroll(findActive && finding)) {
            if (!libraryReady) LibraryRestoreStatus(libraryStore, Modifier.padding(top = headerPadding))
            else if (!preparingMatches) CompositionLocalProvider(LocalMangaCoverFade provides !ordinaryCovers) {
            MotionTabContent(if (showHistory) 1 else 0, Modifier.fillMaxSize()) { tab ->
                val historyReturn = if (tab == 1 && ordinaryCovers)
                    ShelfReturn.rememberFor("history:$findHistory:" + if (findHistory) filter else historyRange,
                        if (findHistory) query else "") else null
                val notices = (if (historyFilters && !pinHistoryFilters) 1 else 0) +
                    (if (copyNotice != null && importCopy != null) 1 else 0)
                historyReturn?.RestoreHistory(historyPosition, visibleHistory,
                    if (splitHistory) notices.coerceAtMost(1) else notices, collectionActive && showHistory)
                val resumeFromHistory: (ReadingProgress) -> Unit = { progress ->
                    if (active && showHistory) {
                        historyReturn?.openingHistory(progress.manga)
                        onContinue(progress)
                    }
                }
                val detailsFromHistory: (Manga) -> Unit = { manga ->
                    if (active && showHistory) {
                        historyReturn?.openingHistory(manga)
                        onDetails(manga)
                    }
                }
                if (tab == 1 && splitHistory) {
                    val selectionAtRender = desktopHistoryBook
                    DesktopReadingHistory(visibleHistory, repository, libraryStore, historyPosition, collectionActive && showHistory,
                        resumeFromHistory, ::removeHistoryWithUndo, Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp,
                            top = headerPadding + rangeHeight + 8.dp, bottom = 16.dp + bottomInset).sceneArrival(scene, 1, 8.dp), desktopHistoryBook,
                        { desktopHistoryBook = it }, detailsFromHistory, warmCovers = warmCovers && showHistory,
                        chapterPositions = chapterPositions,
                        onSelectedDetails = if (adultProfile || findHistory) null else { manga ->
                            // Retain the work explicitly opened after a committed removal, not while undo is available.
                            if (active && showHistory && !finding && selectionAtRender != null &&
                                desktopHistoryBook == selectionAtRender && manga.id !in historyRemoval.pending) {
                                val currentHistory = libraryStore.history.value
                                val opened = currentHistory.firstOrNull { it.manga.sourceId == manga.sourceId &&
                                    it.manga.id == manga.id }
                                if (opened != null && currentHistory.none { it.historyBookKey() == selectionAtRender })
                                    desktopHistoryBook = opened.historyBookKey()
                            }
                            detailsFromHistory(manga)
                        },
                        header = if (historyFilters && !pinHistoryFilters || copyNotice != null && importCopy != null) ({
                            Column(Modifier.fillMaxWidth()) {
                                if (!pinHistoryFilters) historyTabs()
                                if (copyNotice != null && importCopy != null)
                                    CopyShelfImportHint(copyNotice, active && showHistory, importCopy)
                            }
                        }) else null)
                } else if (tab == 1) {
                    val today = localToday()
                    val dates = remember(visibleHistory) { readingHistoryByDay(visibleHistory) }
                    val leadingRows = remember(scene, dates) {
                        if (scene == null) emptyList() else dates.values.asSequence().flatten().take(9).map { it.manga.id }.toList()
                    }
                    HistoryCoverWarmup(dates, repository, warmCovers && showHistory, historyPosition) { "history-${it.id}" }
                    LazyColumn(
                        state = historyPosition,
                        modifier = Modifier.fillMaxSize().then(if (pinHistoryFilters)
                            Modifier.padding(top = headerPadding + rangeHeight) else Modifier),
                        contentPadding = PaddingValues(start = historyInset, end = historyInset,
                            top = if (pinHistoryFilters) 4.dp else headerPadding + 4.dp, bottom = 24.dp + bottomInset),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (historyFilters && !pinHistoryFilters) item(key = "history-ranges") { historyTabs() }
                        if (copyNotice != null && importCopy != null) item(key = "copy-differences") {
                            CopyShelfImportHint(copyNotice, active, importCopy)
                        }
                        if (visibleHistory.isEmpty()) item(key = "empty-history") {
                            if (findHistory && records.isNotEmpty()) EmptyMessage("没有符合条件的阅读记录",
                                "换个关键词，或查看全部记录。", "清除筛选", ::clearFilters)
                            else if (historyRange != 0) EmptyMessage(ReadingRange.entries[historyRange].empty,
                                "换一个范围，或查看所有记录。", "查看全部记录", { historyRange = 0 })
                            else if (desktop) CatalogueState("还没有阅读记录", "读过的作品和上次停下的页码会显示在这里。") {
                                TextButton(onClick = onDiscover) { Text("去发现") }
                            } else EmptyMessage("从第一页开始", "读过的章节会留在这里，下次接着看。", "去发现", onDiscover)
                        }
                        dates.forEach { (date, books) ->
                            item(key = "reading-date:$date", contentType = "history-day") {
                                val day = readingHistoryDay(date, today)
                                if (androidManga) PhoneHistoryDate(day, books.size)
                                else Text(mangaNumberText(day), style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp).semantics { heading() })
                            }
                            items(books, key = { "history-${it.manga.id}" }, contentType = { "reading-history" }) { progress ->
                                val bookKey = progress.manga.sourceId to progress.manga.id
                                val historyActions = listOf(
                                    DesktopMenuAction("继续阅读", icon = Icons.Outlined.AutoStories) { resumeFromHistory(progress) },
                                    DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList) { detailsFromHistory(progress.manga) },
                                    DesktopMenuAction("章节记录", icon = Icons.Outlined.History) { chapterHistoryManga = progress.manga },
                                    DesktopMenuAction("移除阅读记录", icon = Icons.Outlined.DeleteOutline, destructive = true) { removeHistoryWithUndo(progress) })
                                DesktopContextMenuArea(historyActions, backdrop) {
                                Box(Modifier.mangaRowArrival(scene, leadingRows.indexOf(progress.manga.id), 1, 1)) {
                                SwipeToRemove(enabled = !desktop, onRemove = { removeHistoryWithUndo(progress) }, label = "删除阅读记录",
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = if (motion && scene == null) tween(MangaMotion.Content) else null,
                                        placementSpec = if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null,
                                        fadeOutSpec = if (motion) tween(MangaMotion.Quick) else null)) {
                                    Box(Modifier.padding(end = if (desktop) 40.dp else 0.dp)) {
                                    if (androidManga) PhoneReadingRow(progress, repository, resumeFromHistory,
                                        active = collectionActive && showHistory, onDetails = detailsFromHistory,
                                        onManage = { onCancelOpen(); managedBook = bookKey },
                                        onHistory = { onCancelOpen(); managedBook = null; chapterHistoryManga = progress.manga })
                                    else ContinueRow(progress, repository, resumeFromHistory,
                                        onManage = { onCancelOpen(); managedBook = bookKey },
                                        onHistory = { onCancelOpen(); managedBook = null; chapterHistoryManga = progress.manga },
                                        namedHistory = adultProfile)
                                    }
                                    AnchoredActionMenu(active && showHistory && managedBook == bookKey, historyActions,
                                        onDismiss = { managedBook = null }, backdrop = backdrop)
                                }
                                if (desktop) Box(Modifier.align(Alignment.CenterEnd)) {
                                    DesktopMoreButton(historyActions, "阅读记录操作", backdrop = backdrop)
                                }
                                }
                                }
                            }
                        }
                    }
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                        val shelfInset = if (desktop) maxOf((maxWidth - 1360.dp) / 2f, when {
                            maxWidth >= 900.dp -> 32.dp
                            maxWidth < 420.dp -> 14.dp
                            else -> 22.dp
                        }) else 16.dp
                        val gap = if (desktop && maxWidth >= 720.dp) 20.dp else 12.dp
                        val minimumWidth = 94.dp * fontScale
                        val maximum = if (maxWidth >= 840.dp) 6 else if (maxWidth >= 600.dp) 4 else 3
                        val journal = shelfRows && shelfScope == UnifiedShelfScope.LOCAL &&
                            maxWidth - shelfInset * 2 >= 104.dp + 130.dp * fontScale
                        val perShelf = if (journal) MangaLayout.columns(maxWidth, 2, 390.dp * fontScale, gap, shelfInset)
                            else if (desktop) MangaLayout.columns(maxWidth, 8, 150.dp * fontScale, gap, shelfInset)
                            else MangaLayout.columns(maxWidth, maximum, minimumWidth, gap, 16.dp)
                        val bookWidth = (maxWidth - shelfInset * 2 - gap * (perShelf - 1)) / perShelf
                        val jacketWidth = if (journal) minOf(bookWidth * .34f, if (desktop) 106.dp else 90.dp) else bookWidth
                        val copyWidth = if (journal) bookWidth - jacketWidth - 16.dp else bookWidth
                        val decodeSize = if (desktop || journal) density.coverDecodeSize(jacketWidth, .7f) else null
                        val incompleteCopy = shelfScope == UnifiedShelfScope.COPY && !cloudComplete
                        val copyFooter = incompleteCopy && visibleFavorites.size > perShelf * 2 &&
                            cloudHasMore && onMoreCloudFavorites != null
                        val visit = if (ordinaryCovers && shelfScope != UnifiedShelfScope.SITE)
                            ShelfReturn.rememberFor("$coverPlacement:$appliedFilter:$findBooks:$orderName",
                                if (findBooks) query else "") else null
                        visit?.Restore(favoritesPosition, visibleFavorites, copyFooter, collectionActive && !showHistory)
                        BrowseCoverWarmup(visibleFavorites, repository, warmCovers && !showHistory,
                            favoritesPosition, perShelf) { it.sourceId + ":" + it.id }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(perShelf),
                            state = favoritesPosition,
                        modifier = Modifier.fillMaxSize().paneChange(coverPlacement),
                            contentPadding = PaddingValues(start = shelfInset, end = shelfInset,
                                top = headerPadding + if (desktop) 16.dp else 8.dp, bottom = 32.dp + bottomInset),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalArrangement = Arrangement.spacedBy(if (desktop) 16.dp else 10.dp),
                        ) {
                            val recent = visibleHistory.take(if (desktop || androidManga) 3 else 1)
                            if (!findBooks && !revisiting && appliedFilter != PictureFilter && shelfScope == UnifiedShelfScope.LOCAL && recent.isNotEmpty()) item(
                                key = "resume-reading", span = {
                                    androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                                }) {
                                val rotationViewportReady: () -> Boolean = {
                                    val layout = favoritesPosition.layoutInfo
                                    val row = layout.visibleItemsInfo.firstOrNull { it.key == "resume-reading" }
                                    collectionActive && !showHistory && !finding && !managing && !libraryActionsPresent &&
                                        opening == null && draggedFavorite == null && !favoritesPosition.isScrollInProgress &&
                                        row != null && row.size.height > 0 &&
                                        row.offset.y >= layout.viewportStartOffset + headerHeightPx &&
                                        row.offset.y + row.size.height <= layout.viewportEndOffset - with(density) { bottomInset.roundToPx() }
                                }
                                if (androidManga) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).sceneArrival(scene, 1)) {
                                    PhoneResumeShelf(recent, repository, collectionActive && !showHistory,
                                        onDetails = onDetails,
                                        onAll = { onCancelOpen(); showHistory = true },
                                        onContinue = onContinue,
                                        onHistory = { onCancelOpen(); chapterHistoryManga = it },
                                        rotationPaused = resumeRotationPaused,
                                        onRotationPaused = { resumeRotationPaused = it },
                                        rotationViewportReady = rotationViewportReady)
                                } else Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).sceneArrival(scene, 1)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("继续阅读", Modifier.weight(1f).padding(bottom = if (desktop) 10.dp else 0.dp)
                                            .semantics { heading() }, style = if (desktop) browseTitleStyle(24.sp, 31.sp)
                                                else MaterialTheme.typography.titleLarge)
                                        if (!desktop) TextButton(onClick = { onCancelOpen(); showHistory = true },
                                            enabled = active,
                                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                                            Text("阅读记录", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                    if (desktop) DesktopResumeShelf(recent, repository, active && !showHistory, onContinue, onDetails,
                                        onHistory = { chapterHistoryManga = it },
                                        rotation = if (windowsPlatform && !adultProfile) DesktopResumeRotation(
                                            selectedKey = { desktopResumeLead },
                                            onSelect = { desktopResumeLead = it },
                                            paused = { resumeRotationPaused },
                                            onPaused = { resumeRotationPaused = it },
                                            viewportReady = rotationViewportReady) else null)
                                    else ContinueRow(recent.first(), repository, prominent = true,
                                        onContinue = { if (active) onContinue(it) },
                                        onHistory = { if (active) chapterHistoryManga = recent.first().manga },
                                        namedHistory = true)
                                }
                            }
                            val showCollectionHeading = desktop || adultProfile || shelfScope == UnifiedShelfScope.LOCAL
                            if (!findBooks && showCollectionHeading && books.isNotEmpty()) item(
                                key = if (adultProfile) "adult-shelf-section" else "shelf-collection-section", span = {
                                    androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                                }) {
                                val headingWidth = bookWidth * perShelf + gap * (perShelf - 1)
                                val labels = remember(slices) { slices.map { it.second } }
                                val labelSizes = rememberTabLabelPixels(labels, 14.sp, FontWeight.SemiBold, FontWeight.Medium)
                                val minimumTabs = with(density) {
                                    labelSizes.fold(0.dp) { width, px -> width + maxOf(44.dp, px.toDp() + 12.dp) }
                                }
                                val toggleView = shelfScope == UnifiedShelfScope.LOCAL && headingWidth >= 104.dp + 130.dp * fontScale
                                val sort = shelfScope == UnifiedShelfScope.LOCAL && books.size > 1
                                val titleStyle = if (desktop) browseTitleStyle(22.sp, 29.sp)
                                    else if (androidManga) browseTitleStyle(20.sp, 26.sp)
                                    else MaterialTheme.typography.titleLarge
                                val titleRoom = metricSlotWidth("我的收藏", titleStyle) + 16.dp
                                val commands = (if (toggleView) 56.dp else 0.dp) + (if (sort) 56.dp else 0.dp)
                                val tabsBudget = headingWidth - titleRoom - commands - 12.dp
                                val stacked = showSlices && tabsBudget < minimumTabs + 14.dp * labels.size
                                val tabsWidth = if (stacked) headingWidth else minOf(tabsBudget,
                                    minimumTabs + 46.dp * fontScale * labels.size)
                                val sortStyle = MaterialTheme.typography.labelLarge
                                val sortSlot = metricSlotWidth("最近阅读", sortStyle) + 48.dp
                                val remaining = headingWidth - titleRoom - commands - if (showSlices && !stacked)
                                    tabsWidth + 8.dp else metricSlotWidth("8888+", mangaMetricValueStyle())
                                val sortWidth = if (remaining >= sortSlot - 48.dp) sortSlot else 48.dp
                                val sliceTabs: @Composable () -> Unit = {
                                    val enabled = findActive && !showHistory && !managing
                                    val counts = remember(slices) { slices.map { it.third } }
                                    CollectionTabs(labels, sliceIndex, { index ->
                                        val choice = slices[index].first
                                        if (choice != appliedFilter) {
                                            onCancelOpen()
                                            shelfFilter = choice
                                        }
                                    }, Modifier.width(tabsWidth),
                                        enabled = enabled, counts = counts, unit = "本")
                                }
                                Column(Modifier.fillMaxWidth().sceneArrival(scene, 2, 8.dp)) {
                                    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (siteSource != null) ChapterSourceLogo(siteSource.id, siteSource.name, Modifier.size(19.dp))
                                            Text(when {
                                                siteSource != null -> "${siteSource.name}收藏"
                                                desktop && shelfScope == UnifiedShelfScope.COPY -> "拷贝收藏"
                                                else -> "我的收藏"
                                            }, Modifier.weight(1f, fill = false).semantics { heading() },
                                                style = titleStyle,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            if (!showSlices || stacked) Text(visibleFavorites.size.toString() + if (partial) "+" else "",
                                                style = mangaMetricValueStyle(),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.semantics {
                                                    contentDescription = "已显示 ${visibleFavorites.size} 本收藏" +
                                                        if (partial) "，仅统计已载入内容" else ""
                                                })
                                        }
                                        if (showSlices && !stacked) sliceTabs()
                                        if (toggleView) {
                                            val change = if (journal) "切换到封面网格" else "切换到阅读列表"
                                            MotionIconButton(enabled = findActive && !managing && !showHistory,
                                                onClick = { shelfRows = !journal }, tooltip = change, modifier = Modifier.size(48.dp)) {
                                                Icon(if (journal) Icons.Outlined.GridView else Icons.Outlined.ViewList,
                                                    change, Modifier.size(21.dp))
                                            }
                                        }
                                        if (sort)
                                            LocalShelfSort(localOrder, findActive && !showHistory && !managing, backdrop, sortWidth) { order ->
                                                orderName = order.name
                                            }
                                    }
                                    if (stacked) sliceTabs()
                                }
                            }
                            if (revisiting && revisit.isNotEmpty()) item(key = "revisit-reading", span = {
                                androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                            }) {
                                val index = remember(revisit, revisitKey) {
                                    revisit.indexOfFirst { shelfWorkKey(it) == revisitKey }.coerceAtLeast(0)
                                }
                                val book = revisit[index]
                                val available = findActive && !showHistory && !managing
                                savedProgress(book)?.let { cursor ->
                                    Column(Modifier.fillMaxWidth()) {
                                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Text("至少 7 天前读过 · 本章还有余页", Modifier.weight(1f),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            if (revisit.size > 1) TextButton(onClick = {
                                                onCancelOpen()
                                                revisitKey = shelfWorkKey(revisit[(index + 1) % revisit.size])
                                            }, enabled = available, modifier = Modifier.heightIn(min = 48.dp)) {
                                                Text("换一本")
                                                MotionSwap(index + 1, Modifier.padding(start = 6.dp), scaleContent = false) { current ->
                                                    Text(mangaNumberText("$current/${revisit.size}"), style = mangaMetricValueStyle())
                                                }
                                            }
                                        }
                                        Box(Modifier.fillMaxWidth().paneChange(shelfWorkKey(book))) {
                                            key(book.sourceId, book.id) {
                                                ReadingShelfLead(cursor, repository, available, onContinue, onDetails,
                                                    prominent = true, sharedPlacement = "shelf-revisit",
                                                    onHistory = { onCancelOpen(); chapterHistoryManga = book })
                                            }
                                        }
                                    }
                                }
                            }
                            if (siteShelf != null && siteShelf.accountAvailable == true) item(
                                key = "site-collection-controls", span = {
                                    androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                                }) {
                                SiteShelfControls(siteShelf, siteVisible,
                                    onFolder = { id -> runSiteAction { load(id) } },
                                    onRefresh = { runSiteAction { load(refreshFolders = true) } },
                                    onSync = onSiteSync?.takeIf { siteShelf.source.id in siteSyncStates }
                                        ?.let { action -> { action(siteShelf.source.id) } },
                                    syncCount = siteSyncStates[siteShelf.source.id]?.differences?.size ?: 0)
                            }
                            val collectionError = siteShelf?.collectionError
                            if (siteShelf != null && collectionError != null) item(key = "site-collection-error", span = {
                                androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                            }) {
                                SiteShelfStatus(
                                    collectionError,
                                    action = "重试",
                                    enabled = siteVisible && !siteShelf.busy,
                                    onAction = { runSiteAction { retryRead() } },
                                )
                            }
                            if (siteShelf != null && books.isEmpty() && collectionError == null &&
                                siteShelf.nextPage == null) item(key = "site-collection-state", span = {
                                androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                            }) {
                                when {
                                    siteShelf.busy || siteShelf.accountAvailable == null ->
                                        SiteShelfStatus("正在读取站点收藏…", busy = true)
                                    siteShelf.accountAvailable == false -> EmptyMessage("登录${siteShelf.source.name}",
                                        "登录后可查看站点收藏。", "去登录".takeIf { onOpenSiteAccount != null },
                                        { onOpenSiteAccount?.invoke(siteShelf.source.id) })
                                    else -> EmptyMessage("这个收藏夹还是空的", "在${siteShelf.source.name}收藏的作品会显示在这里。",
                                        "去发现", onDiscover)
                                }
                            }
                            if (shelfScope == UnifiedShelfScope.COPY && copyNotice != null && importCopy != null) item(key = "copy-new-favorites", span = {
                                androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                            }) { CopyShelfImportHint(copyNotice, active, importCopy) }
                            if (incompleteCopy) item(key = "cloud-shelf-status", span = {
                                androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                            }) {
                                val readNext = cloudError == null && cloudHasMore
                                val action = when {
                                    cloudLoading -> null
                                    readNext -> onMoreCloudFavorites
                                    else -> onRefreshCloudFavorites
                                }
                                val label = when {
                                    cloudError != null -> "重试"
                                    readNext -> "继续读取"
                                    else -> "刷新"
                                }
                                val status = when {
                                    cloudLoading -> "正在读取拷贝收藏…"
                                    cloudError != null -> "拷贝收藏读取失败"
                                    books.isEmpty() -> "尚未载入拷贝收藏"
                                    else -> "已载入 ${books.size} 部收藏"
                                }
                                SiteShelfStatus(if (cloudShowingCache && cloudCachedOnlyIds.isNotEmpty())
                                    "$status · 含上次缓存" else status,
                                    action = label.takeIf { action != null }, enabled = active && !showHistory,
                                    busy = cloudLoading, onAction = { action?.invoke() })
                            }
                            if (localBrowse && books.isNotEmpty() && appliedFilter != 0 && visibleFavorites.isEmpty())
                                item(key = "shelf-filter-empty", span = {
                                    androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                                }) {
                                    val empty = when (appliedFilter) {
                                        1 -> "还没有可续读的收藏"
                                        2 -> "这些收藏都已有阅读进度"
                                        RevisitFilter -> "本周没有需要回访的收藏"
                                        else -> "收藏的漫画里还没有藏图"
                                    }
                                    EmptyMessage(empty, "仅显示本机书架中的作品。", "查看全部收藏", {
                                        onCancelOpen()
                                        shelfFilter = 0
                                    })
                                }
                            if (findBooks && books.isNotEmpty() && visibleFavorites.isEmpty()) item(
                                key = "empty-filter", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
                            ) {
                                EmptyMessage("没有符合条件的收藏", if (partial) "已载入的作品中没有匹配项。"
                                    else "换个关键词，或查看全部收藏。", "清除筛选", ::clearFilters)
                            }
                            if (siteShelf == null && books.isEmpty() &&
                                (shelfScope == UnifiedShelfScope.LOCAL || !cloudLoading && cloudComplete)) item(
                                key = "empty-collection", span = {
                                    androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                                }) {
                                when {
                                    shelfScope == UnifiedShelfScope.LOCAL && desktop -> CatalogueState("还没有收藏的漫画",
                                        "在作品详情点收藏，漫画就会加入书架。", Modifier.background(
                                            MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(14.dp)).padding(10.dp)) {
                                        TextButton(onClick = onDiscover) { Text("去发现") }
                                    }
                                    shelfScope == UnifiedShelfScope.LOCAL -> EmptyBookshelf(onDiscover, androidManga)
                                    onAddCloudFavorite == null && onOpenAccount != null ->
                                        EmptyMessage("登录拷贝账号", "登录后，这里显示拷贝收藏。", "去登录", onOpenAccount)
                                    else -> EmptyMessage("拷贝书架还是空的", "在拷贝收藏的漫画会显示在这里。", "去发现", onDiscover)
                                }
                            }
                            gridItems(visibleFavorites, key = { _, item -> item.sourceId + ":" + item.id },
                                contentType = { _, _ -> "shelf-book" }) { position, manga ->
                                val local = (manga.sourceId to manga.id) in localKeys
                                val fromCopy = (manga.sourceId to manga.id) in cloudKeys
                                val liveCopyMember = (manga.sourceId to manga.id) in liveCloudKeys
                                val remote = siteShelf != null
                                val allowLocalRemoval = local && !remote
                                val addBook = if (remote) onAddSiteFavorite
                                    else onAddCloudFavorite.takeUnless { fromCopy && !liveCopyMember }
                                val saved = savedProgress(manga)?.takeIf { it.chapterId.isNotBlank() }
                                val preferred = resumeTarget(manga)
                                val hasContinuation = preferred != null || saved != null
                                val cachedCopyProgressUnknown = shelfScope == UnifiedShelfScope.COPY &&
                                    fromCopy && !liveCopyMember && !hasContinuation
                                var cardFocused by remember(manga.id) { mutableStateOf(false) }
                                val keyboardReturn = motionFocusVisible(cardFocused)
                                fun rememberOrigin() {
                                    visit?.opening(manga, visibleFavorites, position, favoritesPosition, keyboardReturn)
                                }
                                val readBook: () -> Unit = {
                                    rememberOrigin()
                                    if (localizeCopyFirstChapter && shelfScope == UnifiedShelfScope.COPY &&
                                        fromCopy && !hasContinuation)
                                        onOpenCopyShelfBook(manga)
                                    else onOpen(manga)
                                }
                                val bookOpening = shownCopyFirstChapter?.takeIf { canAnchorOpening &&
                                    it.manga.id == manga.id && it.manga.sourceId == manga.sourceId }
                                fun chapterCaption(chapterId: String, raw: String) =
                                    copyShelfChapterCaption(repository.copy, manga, chapterId, raw)
                                val shownSaved = saved?.let {
                                    val caption = chapterCaption(it.chapterId, it.chapterTitle)
                                    if (caption == it.chapterTitle) it else it.copy(chapterTitle = caption)
                                }
                                val shownPreferred = preferred?.let {
                                    val caption = chapterCaption(it.chapterId, it.chapterTitle)
                                    if (caption == it.chapterTitle) it else it.copy(chapterTitle = caption)
                                }
                                val knownCopyCaption = cloudMetadata[manga.id]?.takeIf {
                                    liveCopyMember && it.chapterId.isNotBlank() && !hasContinuation
                                }?.let { chapterCaption(it.chapterId, it.chapterTitle).ifBlank { "已保存章节" } }
                                val dragged = ownsFavoriteDrag(manga)
                                val interaction = remember(manga.id) { MutableInteractionSource() }
                                val hovered by interaction.collectIsHoveredAsState()
                                val captionFocused = motionFocusVisible(interaction.collectIsFocusedAsState().value)
                                var bookMenuOpen by remember(manga.id) { mutableStateOf(false) }
                                val desktopTools = desktop && (hovered || cardFocused || bookMenuOpen)
                                val coverKey = remember(manga.id, coverPlacement) { MangaCoverKey(manga.id, coverPlacement) }
                                val bookKey = manga.sourceId to manga.id
                                val manageBook = { onCancelOpen(); managedBook = bookKey }
                                val bookClick = if (managing) manageBook else readBook
                                val shareArtwork = managedBook == bookKey || desktopTools || coverRoute?.selected == coverKey
                                val settle = if (active && motion && shifting && !shareArtwork && !dragged) Modifier.graphicsLayer {
                                    val delta = (targetFilter - shelfMarker.value).coerceIn(-1f, 1f)
                                    val distance = kotlin.math.abs(delta)
                                    translationX = (16.dp + 3.dp * (position % perShelf)).toPx() * delta * filterDirection
                                    translationY = (4.dp * (position / perShelf).coerceAtMost(2)).toPx() * distance
                                    scaleX = 1f - .045f * distance
                                    scaleY = scaleX
                                    alpha = 1f - .22f * distance
                                } else Modifier
                                val openBookDetails = {
                                    rememberOrigin()
                                    onCancelOpen()
                                    coverRoute?.select?.invoke(coverKey)
                                    onDetails(manga)
                                }
                                val pictures = picturesByWork[shelfWorkKey(manga)].orEmpty()
                                val bookActions = listOf(
                                    DesktopMenuAction(if (hasContinuation) "继续阅读" else "开始阅读",
                                        icon = Icons.Outlined.AutoStories, onClick = readBook),
                                    DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList, onClick = openBookDetails),
                                    DesktopMenuAction("章节记录", icon = Icons.Outlined.History) { onCancelOpen(); chapterHistoryManga = manga },
                                    if (pictures.isNotEmpty()) DesktopMenuAction("本作画面 · ${pictures.size}",
                                        icon = Icons.Outlined.Collections) { onCancelOpen(); openPictures(manga) } else null,
                                    when {
                                        allowLocalRemoval -> DesktopMenuAction("移出本机收藏", icon = Icons.Outlined.BookmarkRemove, destructive = true) { removeFavoriteWithUndo(manga) }
                                        !local && addBook != null -> DesktopMenuAction("加入本机收藏", icon = Icons.Outlined.BookmarkAdd) { addBook(manga) }
                                        else -> null
                                    },
                                    if (remote) DesktopMenuAction("移出站点收藏", icon = Icons.Outlined.BookmarkRemove,
                                        enabled = siteVisible && siteShelf?.busy == false, destructive = true) { removeSiteBook(manga) } else null,
                                ).filterNotNull()
                                DesktopContextMenuArea(bookActions, backdrop) {
                                ShelfEntryLayout(journal, jacketWidth, Modifier.fillMaxWidth().then(if (desktop) Modifier
                                    .hoverable(interaction).onFocusChanged { cardFocused = it.hasFocus }.focusGroup()
                                    else Modifier).animateItem(
                                    fadeInSpec = if (motion && scene == null) tween(MangaMotion.Content) else null,
                                    placementSpec = if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null,
                                    fadeOutSpec = if (motion) tween(MangaMotion.Quick) else null)
                                    .mangaRowArrival(scene?.takeUnless { dragged || shifting || coverRoute?.selected == coverKey },
                                        position, perShelf, 3)
                                    .zIndex(if (dragged) 8f else 0f).then(settle), artwork = {
                                    Box(Modifier.fillMaxWidth()) {
                                    SwipeToRemove(onRemove = { removeFavoriteWithUndo(manga) },
                                        label = "移出本机收藏", enabled = allowLocalRemoval && !dragged && !desktop) {
                                        BookshelfBook(
                                            manga, repository, shownSaved,
                                            resumeTarget = shownPreferred,
                                            cloudChapterCaption = knownCopyCaption,
                                            cachedCopyProgressUnknown = cachedCopyProgressUnknown,
                                            opening = opening?.let { it !== copyFirstChapter &&
                                                it.manga.id == manga.id && it.loading } == true,
                                            onOpen = bookClick, managing = managing,
                                            dragging = dragged, dragEnabled = allowLocalRemoval,
                                            deleteArmed = dragged && trashArmed,
                                            onDragStart = { point ->
                                                onCancelOpen()
                                                managedBook = null
                                                if (allowLocalRemoval) { draggedFavorite = manga; dragPoint = point }
                                            },
                                            onDragMove = { if (ownsFavoriteDrag(manga)) dragPoint = it },
                                            onDragEnd = { point ->
                                                if (ownsFavoriteDrag(manga)) {
                                                    val removed = allowLocalRemoval && isTrashDrop(point) && removeFavoriteWithUndo(manga)
                                                    draggedFavorite = null
                                                    dragPoint = Offset.Unspecified
                                                    removed && shelfScope == UnifiedShelfScope.LOCAL
                                                } else false
                                            },
                                            onDragCancel = {
                                                if (ownsFavoriteDrag(manga)) {
                                                    draggedFavorite = null
                                                    dragPoint = Offset.Unspecified
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth().aspectRatio(.7f),
                                            decodeSize = decodeSize,
                                            coverPlacement = coverPlacement.takeIf { shareArtwork },
                                        )
                                    }
                                    if (fromCopy) Row(Modifier.align(Alignment.TopStart).padding(6.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = .86f))
                                        .padding(horizontal = 5.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                        if (local && liveCopyMember) Icon(Icons.Outlined.Bookmarks, "本机与拷贝", Modifier.size(13.dp))
                                        ChapterSourceLogo("copy", if (liveCopyMember) "拷贝" else "拷贝缓存", Modifier.size(15.dp))
                                    }
                                    if (managing && !dragged && bookOpening == null) {
                                        ArtworkMoreButton("管理《${manga.title}》", managedBook == bookKey,
                                            active && !showHistory, manageBook, Modifier.align(Alignment.TopEnd))
                                    } else if (!managing && (fromCopy || remote) && addBook != null) {
                                        Box(Modifier.align(Alignment.TopEnd)) {
                                            ShelfLocalAddition(local, active, desktopTools) { addBook(manga) }
                                        }
                                    }
                                    if (desktop) Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                                        CopyShelfTool(desktopTools) {
                                            Surface(shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.surface.copy(alpha = .94f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    MotionIconButton(onClick = openBookDetails, enabled = active && desktopTools,
                                                        tooltip = "详情与目录", modifier = Modifier.size(36.dp)) {
                                                        Icon(Icons.AutoMirrored.Outlined.MenuBook, "详情与目录", Modifier.size(17.dp))
                                                    }
                                                    DesktopMoreButton(bookActions, "书架作品操作", backdrop = backdrop,
                                                        onExpandedChange = { bookMenuOpen = it })
                                                }
                                            }
                                        }
                                    }
                                    if (bookOpening != null) key(bookOpening.copyShelfFirstChapterAttempt, bookOpening.loading) {
                                        // Windows already reveals details and its context actions above the artwork.
                                        // Fit this receipt to its contents beneath them, not to every cover edge.
                                        val cue = if (windowsPlatform)
                                            Modifier.align(Alignment.BottomEnd).padding(4.dp).widthIn(max = 224.dp)
                                        else Modifier.align(Alignment.BottomCenter).padding(4.dp).fillMaxWidth()
                                        CopyShelfOpeningCue(bookOpening, inBook = true, onRetry = onRetryCopyShelfBook,
                                            onDismiss = onDismissCopyShelfBook, modifier = cue)
                                    }
                                    }
                                }) {
                                    Box(Modifier.fillMaxWidth()) {
                                        Column(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                            .then(visit?.focusTarget(manga) ?: Modifier)
                                            .then(if (captionFocused) Modifier.background(
                                                MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(8.dp)) else Modifier)
                                            .semantics(mergeDescendants = true) { contentDescription = manga.title }
                                            .combinedClickable(interactionSource = interaction, indication = null,
                                                enabled = active,
                                                onClickLabel = if (managing) "管理收藏" else if (hasContinuation) "继续阅读" else "开始阅读",
                                                onLongClickLabel = "书架作品操作",
                                                onLongClick = manageBook,
                                                onClick = bookClick)
                                            .motionPress(interaction, pressedScale = .99f, enabled = active)
                                            .padding(start = 2.dp, end = 2.dp, top = 9.dp, bottom = 5.dp)) {
                                            Text(manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                                                style = MaterialTheme.typography.titleSmall.copy(lineBreak = LineBreak.Heading),
                                                fontSize = if (desktop) 16.sp else 15.sp, lineHeight = if (desktop) 22.sp else 20.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = if (journal) 3 else 2, overflow = TextOverflow.Ellipsis)
                                            if (journal) {
                                                val byline = remember(manga.authors, manga.tags) {
                                                    manga.authors.filter(String::isNotBlank).take(2).joinToString(" · ")
                                                        .ifBlank { manga.tags.filter(String::isNotBlank).take(3).joinToString(" · ") }
                                                }
                                                if (byline.isNotBlank()) Text(byline, Modifier.padding(top = 4.dp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            // An adopted cloud chapter has no observed local page cursor.
                                            if (shownPreferred == null && shownSaved != null)
                                                ShelfBookLocation(shownSaved, copyWidth - 4.dp, fontScale,
                                                    showRemaining = shelfScope == UnifiedShelfScope.LOCAL &&
                                                        localOrder == LocalShelfOrder.FEWEST)
                                            else Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                val progressText = shownPreferred?.chapterTitle?.ifBlank { "继续阅读" }
                                                    ?: knownCopyCaption?.let { "拷贝 · $it" }
                                                    ?: if (cachedCopyProgressUnknown) "进度待确认" else "未读"
                                                if (shownPreferred != null) Icon(Icons.Outlined.AutoStories,
                                                    "已采用拷贝进度", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                                Text(mangaNumberText(progressText), color = if (shownPreferred != null)
                                                    MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    style = MaterialTheme.typography.labelSmall, fontSize = 12.sp,
                                                    lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                            val note = when {
                                                shelfScope != UnifiedShelfScope.LOCAL -> null
                                                localOrder == LocalShelfOrder.PICKS -> suggestions[shelfWorkKey(manga)]?.second
                                                localOrder == LocalShelfOrder.DAYS ->
                                                    readingDays[shelfWorkKey(manga)]?.let { "读过 $it 天" }
                                                localOrder == LocalShelfOrder.PICTURES && pictures.isNotEmpty() ->
                                                    "收藏画面 ${pictures.size} 组"
                                                else -> null
                                            }
                                            if (note != null) {
                                                MotionSwap(note, Modifier.padding(top = 2.dp), scaleContent = false) { text ->
                                                    Text(mangaNumberText(text), style = MaterialTheme.typography.labelMedium,
                                                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                                                        color = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                            if (adultProfile && !remote) MangaBrowseSource(manga,
                                                Modifier.padding(top = 3.dp))
                                        }
                                        AnchoredActionMenu(active && !showHistory && managedBook == bookKey, bookActions,
                                            onDismiss = { managedBook = null }, backdrop = backdrop)
                                    }
                                }
                                }
                            }
                            if (copyFooter && onMoreCloudFavorites != null) item(key = "cloud-shelf-more", span = {
                                androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                            }) {
                                when {
                                    cloudLoading -> SiteShelfStatus("正在读取拷贝收藏…", busy = true)
                                    cloudError != null -> SiteShelfStatus("拷贝收藏读取失败",
                                        "重试".takeIf { onRefreshCloudFavorites != null }, active && !showHistory,
                                        onAction = { onRefreshCloudFavorites?.invoke() })
                                    else -> TextButton(onClick = onMoreCloudFavorites, enabled = active && !showHistory,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                        Text("加载更多拷贝收藏")
                                    }
                                }
                            }
                            if (siteShelf != null && siteShelf.nextPage != null) item(key = "site-collection-more", span = {
                                androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                            }) {
                                val canLoad = siteVisible && !siteShelf.busy
                                when {
                                    siteShelf.loadingMore -> SiteShelfStatus("正在读取下一页收藏…", busy = true)
                                    siteShelf.nextPageFailed -> SiteShelfStatus("下一页收藏暂未读取", "重试下一页", canLoad,
                                        onAction = { runSiteAction { retryRead() } })
                                    else -> TextButton(onClick = { runSiteAction { loadMore() } },
                                        enabled = canLoad, modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                                        Text("加载更多收藏")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
            if (pinHistoryFilters && libraryReady && !preparingMatches) {
                Box(Modifier.align(Alignment.TopStart).padding(top = headerPadding)
                    .padding(horizontal = if (splitHistory) 20.dp else historyInset)
                    .widthIn(max = 620.dp).fillMaxWidth().height(rangeHeight)) { historyTabs() }
            }
            if (desktop && libraryReady && !preparingMatches && (!showHistory || !splitHistory)) {
                val track = Modifier.align(Alignment.CenterEnd).padding(top = headerPadding + rangeHeight, bottom = bottomInset)
                if (showHistory) DesktopVerticalScrollbar(historyPosition, track)
                else DesktopVerticalScrollbar(favoritesPosition, track)
            }
            if (copyFirstChapter == null) {
                LibraryOpeningNotice(opening?.takeIf { sourceIncluded(it.manga.sourceId) }, onRetryOpen, onCancelOpen,
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).widthIn(max = 480.dp))
            } else if (!canAnchorOpening && shownCopyFirstChapter != null) {
                key(shownCopyFirstChapter.copyShelfFirstChapterAttempt, shownCopyFirstChapter.loading) {
                    CopyShelfOpeningCue(shownCopyFirstChapter, inBook = false, onRetry = onRetryCopyShelfBook,
                        onDismiss = onDismissCopyShelfBook,
                        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(8.dp).widthIn(max = 288.dp))
                }
            }
        }
        }
    }
        val selectShelf: (Int) -> Unit = { index ->
            val destination = shelfOptions.getOrNull(index)?.first ?: UnifiedShelfScope.LOCAL.name
            if (active && (destination != scopeName || showHistory)) {
                onCancelOpen()
                managedBook = null
                scopeName = destination
                showHistory = false
            }
        }
        val scopeTabs: @Composable (Modifier, Dp) -> Unit = { modifier, height ->
            FittedChoiceTabs(shelfLabels, selectedShelfIndex, selectShelf, active, modifier, height,
                if (adultProfile) ({ index ->
                    val source = siteSources.firstOrNull { it.id == shelfOptions[index].first }
                    if (source != null) {
                        ChapterSourceLogo(source.id, source.name, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                    }
                }) else null)
        }
        val findButton: @Composable () -> Unit = {
            val label = if (showHistory) "查找阅读记录" else "查找收藏"
            if (managing) MotionIconButton(onClick = { managing = false }, enabled = active,
                modifier = Modifier.size(48.dp), tooltip = "完成管理") {
                Icon(Icons.Outlined.Check, "完成管理", Modifier.size(21.dp), tint = MaterialTheme.colorScheme.primary)
            } else MotionIconButton(onClick = ::openFind, enabled = findActive && findAvailable,
                modifier = Modifier.size(if (desktop) 44.dp else 48.dp),
                tooltip = if (desktop) "$label · Ctrl+F" else label) {
                Icon(Icons.Outlined.Search, label, Modifier.size(20.dp))
            }
        }
        val openHistory = { onCancelOpen(); showHistory = true }
        val moreButton: @Composable () -> Unit = {
            Box {
                MotionIconButton(onClick = {
                    pendingLibraryTool = null
                    libraryActionsOpen = !libraryActionsOpen
                }, enabled = active, modifier = Modifier.size(if (desktop) 44.dp else 48.dp), tooltip = "书架工具") {
                    Icon(Icons.Outlined.MoreHoriz, "书架工具", Modifier.size(22.dp))
                }
                CompactGlassPopover(libraryActionsOpen, backdrop, onDismiss = { libraryActionsOpen = false },
                    maximumWidth = (216.dp * headerScale).coerceAtMost(320.dp),
                    onPresenceChange = { present ->
                        libraryActionsPresent = present
                        if (!present) {
                            val destination = pendingLibraryTool
                            pendingLibraryTool = null
                            if (active) when (destination) {
                                LibraryToolDestination.FIND -> {
                                    if (findAvailable && libraryReady) openFind()
                                    Unit
                                }
                                LibraryToolDestination.MANAGE -> { onCancelOpen(); managing = !managing }
                                LibraryToolDestination.HISTORY -> openHistory()
                                LibraryToolDestination.COLLECTIONS -> openPictures()
                                LibraryToolDestination.STATS -> showStats = true
                                LibraryToolDestination.COPY_SYNC -> onCopySync?.invoke()
                                LibraryToolDestination.PROGRESS_SYNC -> onAdultProgressSync?.invoke()
                                LibraryToolDestination.ACCOUNT -> onOpenAccount?.invoke()
                                null -> Unit
                            }
                        }
                    }) {
                    fun choose(tool: LibraryToolDestination) {
                        if (!active || !libraryActionsOpen) return
                        pendingLibraryTool = tool
                        libraryActionsOpen = false
                    }
                    if (findInMenu && findAvailable && !managing) LibraryToolAction(Icons.Outlined.Search,
                        if (showHistory) "查找阅读记录" else "查找收藏") { choose(LibraryToolDestination.FIND) }
                    if (!showHistory && !directHistory) LibraryToolAction(Icons.Outlined.History, "阅读记录") {
                        choose(LibraryToolDestination.HISTORY)
                    }
                    if (!showHistory && (managing || books.isNotEmpty())) LibraryToolAction(
                        if (managing) Icons.Outlined.Check else Icons.Outlined.Bookmarks,
                        if (managing) "完成管理" else "管理收藏") { choose(LibraryToolDestination.MANAGE) }
                    LibraryToolAction(Icons.Outlined.Collections, "画面收藏", collections.size.toString()) {
                        choose(LibraryToolDestination.COLLECTIONS)
                    }
                    if (!directStats) LibraryToolAction(Icons.Outlined.BarChart, "阅读统计") {
                        choose(LibraryToolDestination.STATS)
                    }
                    if (showHistory && onAdultProgressSync != null) LibraryToolAction(
                        Icons.Outlined.Sync, "同步成人阅读进度") { choose(LibraryToolDestination.PROGRESS_SYNC) }
                    if (onCopySync != null) LibraryToolAction(Icons.Outlined.Sync, "拷贝同步",
                        copySyncState?.differences?.size?.takeIf { it > 0 }?.toString()) {
                        choose(LibraryToolDestination.COPY_SYNC)
                    }
                    if (onOpenAccount != null) LibraryToolAction(Icons.Outlined.AccountCircle,
                        if (adultProfile) "来源账号" else "拷贝账号") { choose(LibraryToolDestination.ACCOUNT) }
                }
            }
        }
        if (finding) {
            val scopeLabel = if (showHistory) historyTitle else shelfLabels[selectedShelfIndex] + "收藏"
            LibraryFindToolbar(scopeLabel, showHistory, query, { query = it },
                filter, { filter = it }, when {
                    preparingMatches -> null
                    showHistory -> visibleHistory.size
                    else -> visibleFavorites.size
                }, partial, findActive, focusFind, { focusFind = false }, ::closeFind, backdrop,
                Modifier.align(Alignment.TopCenter).onSizeChanged { headerHeightPx = it.height }
                    .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
                    .padding(horizontal = if (desktop) 20.dp else 8.dp, vertical = if (desktop) 8.dp else 2.dp),
                phone = androidManga)
        } else if (desktop) {
            val title = if (showHistory) historyTitle else shelfTitle
            val heading = !hasShelfTabs || showHistory || maxWidth >= 600.dp * headerScale
            val sourceWidth = if (adultProfile) 304.dp else 192.dp
            val inset = MangaLayout.sidePadding(maxWidth)
            // Keep navigation, scope selection and the two primary commands on one baseline.
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().semantics { paneTitle = title }
                .onSizeChanged { headerHeightPx = it.height }.sceneArrival(headerClock, 0, 6.dp)
                .padding(horizontal = inset, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                navigation()
                if (showHistory) MotionIconButton(onClick = { showHistory = false }, enabled = active,
                    modifier = Modifier.size(44.dp), tooltip = "返回书架") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回书架", Modifier.size(20.dp))
                }
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (heading) DesktopPageHeading(title, Modifier.widthIn(max = 184.dp * headerScale))
                    if (!showHistory && hasShelfTabs)
                        scopeTabs(Modifier.widthIn(max = sourceWidth * headerScale).fillMaxWidth(), 44.dp)
                }
                if (!showHistory && directHistory) {
                    if (namedHistory) TextButton(onClick = openHistory, enabled = active,
                        modifier = Modifier.heightIn(min = 44.dp)) {
                        Icon(Icons.Outlined.History, null, Modifier.size(18.dp))
                        Text("阅读记录", Modifier.padding(start = 8.dp), maxLines = 1)
                    } else MotionIconButton(onClick = openHistory, enabled = active, modifier = Modifier.size(44.dp),
                        tooltip = "阅读记录") { Icon(Icons.Outlined.History, "阅读记录", Modifier.size(20.dp)) }
                }
                if (directStats) MotionIconButton(onClick = { showStats = true }, enabled = active && libraryReady,
                    modifier = Modifier.size(44.dp), tooltip = "阅读统计") {
                    Icon(Icons.Outlined.BarChart, "阅读统计", Modifier.size(20.dp))
                }
                if (!findInMenu) findButton()
                moreButton()
            }
        } else Column(Modifier.align(Alignment.TopCenter).onSizeChanged { headerHeightPx = it.height }
            .sceneArrival(headerClock, 0, 6.dp)
            .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
            .padding(horizontal = 8.dp, vertical = 2.dp)) {
            val hasLeading = showHistory || hasShelfTabs
            PageTitleHeader(if (showHistory) historyTitle else shelfTitle, backdrop, navigation,
                leadingWidth = if (hasLeading) shelfWidth else 0.dp,
                leading = if (hasLeading) ({
                    if (showHistory) Row(Modifier.width(shelfWidth),
                        verticalAlignment = Alignment.CenterVertically) {
                        MotionIconButton(onClick = { showHistory = false }, enabled = active, modifier = Modifier.size(44.dp),
                            tooltip = "返回书架") {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回书架", Modifier.size(19.dp))
                        }
                        if (historyMenu && historyRanges != null) {
                            ReadingRangeMenu(historyRanges, historyRange, collectionActive, Modifier.weight(1f),
                                title = historyTitle) { index ->
                                if (collectionActive && historyRange != index) {
                                    onCancelOpen()
                                    historyRange = index
                                }
                            }
                        } else Text(historyTitle, style = MaterialTheme.typography.labelMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else LiquidGlassSurface(backdrop, Modifier.width(shelfWidth), cornerRadius = 22.dp,
                        role = GlassSurfaceRole.NAVIGATION, trackPointer = true) {
                        scopeTabs(Modifier.fillMaxWidth(), 44.dp)
                    }
                }) else null,
                summary = if (hasLeading) null else ({
                    Text(shelfTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }),
                actions = {
                    toolbar {
                        if (!findInMenu) findButton()
                        moreButton()
                    }
                })
        }
        AnimatedVisibility(
            visible = draggedFavorite != null,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp),
            enter = fadeIn(tween(if (motion) MangaMotion.Content else 0)) +
                scaleIn(tween(if (motion) MangaMotion.Chrome else 0), initialScale = if (motion) .9f else 1f),
            exit = fadeOut(tween(if (motion) MangaMotion.Quick else 0)) +
                scaleOut(tween(if (motion) MangaMotion.Quick else 0), targetScale = if (motion) .94f else 1f),
        ) {
            Surface(
                modifier = Modifier.size(72.dp).onGloballyPositioned { trashBounds = it.boundsInRoot() },
                shape = CircleShape,
                color = trashColor,
                tonalElevation = 0.dp,
                shadowElevation = if (trashArmed) 10.dp else 5.dp,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = if (trashArmed) "松手删除收藏" else "拖到这里删除",
                        modifier = Modifier.size(27.dp).graphicsLayer { scaleX = trashEmphasis.value; scaleY = scaleX },
                        tint = if (trashArmed) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        MangaSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp))
    }
}

@Composable
private fun LocalShelfSort(order: LocalShelfOrder, active: Boolean, backdrop: HazeState, width: Dp,
    onSelect: (LocalShelfOrder) -> Unit) {
    var expanded by remember(active) { mutableStateOf(false) }
    val label = "本机收藏排序，当前${order.title}"
    Box {
        val color = if (order == LocalShelfOrder.RECENT) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.primary
        if (width > 48.dp) TextButton(onClick = { expanded = !expanded }, enabled = active,
            modifier = Modifier.width(width).heightIn(min = 48.dp).semantics { contentDescription = label },
            contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(Icons.AutoMirrored.Outlined.Sort, null, Modifier.size(20.dp), tint = color)
            Spacer(Modifier.width(4.dp))
            Text(order.short, style = MaterialTheme.typography.labelLarge, color = color,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else MotionIconButton(onClick = { expanded = !expanded }, enabled = active, modifier = Modifier.size(48.dp),
            tooltip = label.takeUnless { expanded }) {
            Icon(Icons.AutoMirrored.Outlined.Sort, label, Modifier.size(20.dp), tint = color)
        }
        AnchoredActionMenu(expanded && active, LocalShelfOrder.entries.map { choice ->
            ActionMenuEntry(choice.title, selected = order == choice) { onSelect(choice) }
        }, onDismiss = { expanded = false }, backdrop = backdrop)
    }
}

/** A confirmed local addition briefly occupies its original badge on a cloud or site cover. */
@Composable
private fun ShelfLocalAddition(local: Boolean, active: Boolean, coveredByTools: Boolean, onClick: () -> Unit) {
    var wasLocal by remember { mutableStateOf(local) }
    var receipt by remember { mutableStateOf(false) }
    LaunchedEffect(local, active) {
        val added = active && local && !wasLocal
        wasLocal = local
        receipt = added
        if (added) {
            delay(1_050L)
            receipt = false
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val success = mangaStatusColors().success
    CopyShelfTool(!coveredByTools && (!local || receipt || active && !wasLocal)) {
        val action = if (local || coveredByTools) Modifier else Modifier.clickable(
            interactionSource = interaction, indication = null, enabled = active, role = Role.Button,
            onClickLabel = "加入本机书架", onClick = onClick).motionPress(interaction, active)
        Box(Modifier.size(48.dp).then(action), contentAlignment = Alignment.Center) {
            Surface(shape = RoundedCornerShape(10.dp), color = colors.surface.copy(alpha = .9f)) {
                MotionSwap(local, Modifier.size(30.dp)) { added ->
                    Icon(if (added) Icons.Outlined.Check else Icons.Outlined.BookmarkAdd,
                        if (added) "已加入本机书架" else "加入本机书架", Modifier.size(16.dp),
                        tint = if (added) success else colors.onSurface)
                }
            }
            DesktopIconTooltip("加入本机书架", interaction, active && !local && !coveredByTools)
        }
    }
}

/** A read-only difference notice opens the comparison; it never starts an import. */
@Composable
private fun CopyShelfImportHint(state: CopyShelfSyncState, active: Boolean, onImport: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val favorites = state.differences.count { it.kind == dev.mangaflow.account.CopySyncDifferenceKind.FAVORITE }
    val progress = state.differences.size - favorites
    val description = "查看拷贝同步差异，收藏 " + favorites + " 项，进度 " + progress + " 项" +
        if (state.favoritesError != null || state.progressError != null) "，部分检查未完成" else ""
    TextButton(onClick = onImport, enabled = active,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
        shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 3.dp)) {
        Icon(Icons.Outlined.Sync, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
        Text(if (state.differences.isNotEmpty()) "拷贝差异" else "检查未完成", Modifier.weight(1f).padding(horizontal = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (favorites > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Bookmarks, null, Modifier.size(13.dp), tint = colors.onSurfaceVariant)
            Text(favorites.toString(), Modifier.padding(start = 3.dp, end = 8.dp),
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        if (progress > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.History, null, Modifier.size(13.dp), tint = colors.onSurfaceVariant)
            Text(progress.toString(), Modifier.padding(start = 3.dp, end = 8.dp),
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        dev.mangaflow.ui.motion.MotionSwap(state.busy, Modifier.size(18.dp)) { busy ->
            if (busy) dev.mangaflow.ui.motion.MotionBusyIndicator(Modifier.size(14.dp), strokeWidth = 1.4.dp)
            else Icon(Icons.Outlined.ChevronRight, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
        }
    }
}


/** Extra shelf actions share one anchored menu on desktop and phone. */
@Composable
private fun LibraryToolAction(icon: ImageVector, label: String, count: String? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .motionPress(interaction, pressedScale = .98f)
        .heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(17.dp), tint = colors.onSurface.copy(alpha = .86f))
        Text(label, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 20.sp,
            color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (count != null) Text(count, Modifier.widthIn(max = 68.dp), style = mangaMetricValueStyle(),
            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}


@Composable
private fun SiteShelfControls(
    shelf: ProfileSiteShelf,
    active: Boolean,
    onFolder: (String) -> Unit,
    onRefresh: () -> Unit,
    onSync: (() -> Unit)?,
    syncCount: Int,
) {
    val canEdit = active && !shelf.busy
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (shelf.folders.size > 1) Box(Modifier.weight(1f)) {
            val folders = shelf.folders
            FittedChoiceTabs(folders.map { it.title }, folders.indexOfFirst { it.id == shelf.folderId }.coerceAtLeast(0),
                { index -> if (canEdit && folders[index].id != shelf.folderId) onFolder(folders[index].id) },
                canEdit, Modifier.fillMaxWidth(), 48.dp)
        } else Spacer(Modifier.weight(1f))
        if (onSync != null) MotionIconButton(onClick = onSync, enabled = active,
            modifier = Modifier.size(48.dp), tooltip = if (syncCount > 0) "查看 $syncCount 项${shelf.source.name}收藏差异"
                else "同步${shelf.source.name}收藏") {
            Icon(Icons.Outlined.Sync, "同步${shelf.source.name}收藏", Modifier.size(18.dp))
        }
        MotionIconButton(onClick = onRefresh, enabled = canEdit,
            modifier = Modifier.size(48.dp), tooltip = "刷新站点收藏") {
            Icon(Icons.Outlined.Refresh, "刷新站点收藏", Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SiteShelfStatus(
    message: String,
    action: String? = null,
    enabled: Boolean = false,
    busy: Boolean = false,
    onAction: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (busy) dev.mangaflow.ui.motion.MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
        Text(message, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (action != null) TextButton(onClick = onAction, enabled = enabled,
            colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface)) {
            Text(action, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun EmptyBookshelf(onDiscover: () -> Unit, editorial: Boolean) {
    Column(Modifier.fillMaxWidth().padding(
        horizontal = if (editorial) 0.dp else 24.dp, vertical = if (editorial) 14.dp else 36.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (editorial) "还没有收藏" else "书架还空着", style = MaterialTheme.typography.titleSmall)
        Text(if (editorial) "在作品详情点收藏，即可在这里找到它。" else "收藏喜欢的漫画，放好后点书接着读。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onDiscover) { Text("去发现") }
    }
}

/** Keep only the actual action buttons interactive so a drag can still scroll the shelf. */
@Composable
private fun CopyShelfOpeningCue(
    state: LibraryOpenState, inBook: Boolean,
    onRetry: (LibraryOpenState) -> Unit, onDismiss: (LibraryOpenState) -> Unit, modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dismissLabel = if (state.loading) "取消打开《${state.manga.title}》" else "收起《${state.manga.title}》的错误"
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainer),
        horizontalAlignment = Alignment.End) {
        if (!inBook) Text(state.manga.title, Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp),
            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (state.loading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (inBook) "打开中" else "正在打开章节…",
                    Modifier.padding(start = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelMedium, maxLines = 1)
                MotionIconButton({ onDismiss(state) }, Modifier.size(44.dp)
                    .semantics { contentDescription = dismissLabel }, tooltip = dismissLabel) {
                    Text("取消", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        } else {
            Text(state.error ?: "暂时无法打开，请重试。",
                Modifier.padding(start = 7.dp, end = 7.dp, top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = colors.error, style = MaterialTheme.typography.labelSmall,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row {
                val retryLabel = "重试打开《${state.manga.title}》"
                MotionIconButton({ onRetry(state) }, Modifier.size(44.dp), tooltip = retryLabel) {
                    Icon(Icons.Outlined.Refresh, retryLabel, Modifier.size(18.dp))
                }
                MotionIconButton({ onDismiss(state) }, Modifier.size(44.dp), tooltip = dismissLabel) {
                    Icon(Icons.Outlined.Close, dismissLabel, Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
internal fun LibraryOpeningNotice(
    state: LibraryOpenState?, onRetry: () -> Unit, onCancel: () -> Unit, modifier: Modifier,
) {
    val busyVisible = rememberDelayedBusy(state?.loading == true)
    if (state == null || (state.loading && !busyVisible)) return
    Surface(modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 4.dp) {
        Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)) {
            Text(state.manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (state.loading) "正在打开章节…" else state.error ?: "暂时无法打开，请重试。",
                style = MaterialTheme.typography.bodySmall,
                color = if (state.loading) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 3.dp), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text(if (state.loading) "取消" else "收起") }
                if (!state.loading) TextButton(onClick = onRetry) { Text("重试") }
            }
        }
    }
}
