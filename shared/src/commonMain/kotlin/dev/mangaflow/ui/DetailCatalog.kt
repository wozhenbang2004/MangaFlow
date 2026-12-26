package dev.mangaflow.ui

import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Tune
import dev.mangaflow.ui.platform.*

import dev.mangaflow.platform.*

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as groupItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import dev.mangaflow.ui.motion.MotionTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.data.ChapterVariant
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Page
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.ChapterPreparationPhase
import dev.mangaflow.storage.ChapterPreparationState
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.motionFocusVisible
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private enum class CatalogReading(val label: String) {
    ALL("全部"), NEW("未读"), STARTED("在读"), FINISHED("读完"), DOWNLOADED("已下载")
}

// The reading groups share one snapshot of chapter identity and reading progress. Switching a tab
// does not rescan variants, and an in-flight projection cannot own taps for the next query.
private class ChapterBuckets(val rows: List<Chapter>) {
    val unread = mutableListOf<Chapter>()
    val started = mutableListOf<Chapter>()
    val finished = mutableListOf<Chapter>()
    val downloaded = mutableListOf<Chapter>()

    fun insert(row: Chapter, progress: ReadingProgress?) {
        when {
            progress == null -> unread.add(row)
            detailReadingFraction(progress) == 1f -> finished.add(row)
            else -> started.add(row)
        }
    }

    fun readingRows(filter: CatalogReading): List<Chapter> = when (filter) {
        CatalogReading.ALL -> rows
        CatalogReading.DOWNLOADED -> downloaded
        CatalogReading.NEW -> unread
        CatalogReading.STARTED -> started
        CatalogReading.FINISHED -> finished
    }
}

@Composable
private fun rememberChapterBuckets(
    rows: List<Chapter>?, positions: Map<String, ReadingProgress>?, latest: ReadingProgress?,
    completeIds: Set<String>,
): ChapterBuckets? {
    if (rows == null) return null
    fun build(context: kotlin.coroutines.CoroutineContext): ChapterBuckets {
        val groups = ChapterBuckets(rows)
        for ((index, row) in rows.withIndex()) {
            if (index % 64 == 0) context.ensureActive()
            if (positions != null) groups.insert(row, ChapterKeys(row).progress(positions, latest))
            if (completeIds.isNotEmpty() && (row.id in completeIds || row.variants.any { it.storageId in completeIds }))
                groups.downloaded.add(row)
        }
        return groups
    }
    if (rows.size < 256) return remember(rows, positions, latest, completeIds) { build(kotlin.coroutines.EmptyCoroutineContext) }
    val result = remember(rows, positions, latest, completeIds) { mutableStateOf<ChapterBuckets?>(null) }
    LaunchedEffect(result) {
        result.value = withContext(Dispatchers.Default) { build(coroutineContext) }
    }
    return result.value
}

private class CatalogCounts {
    var total = 0
    var finished = 0
    var started = 0

    var firstUnread: Chapter? = null
    var lastOpen: ReadingProgress? = null
    val segments = mutableListOf<Float>()

    fun include(chapter: Chapter, saved: ReadingProgress?) {
        total++
        val fraction = detailReadingFraction(saved)
        segments.add(fraction ?: 0f)
        if (saved == null) {
            if (firstUnread == null) firstUnread = chapter
        } else if (fraction == 1f) finished++ else {
            started++
            if (saved.chapterId.isNotBlank() && (lastOpen?.updatedAt ?: -1L) < saved.updatedAt) lastOpen = saved
        }
    }
}

@Composable
internal fun CatalogReadingOverview(
    chapters: List<Chapter>, positions: Map<String, ReadingProgress>?, latest: ReadingProgress?,
    enabled: Boolean, onResume: (ReadingProgress) -> Unit, onUnread: (Chapter) -> Unit,
) {
    if (chapters.isEmpty() || positions == null || (positions.isEmpty() && latest == null)) return
    var counts by remember(chapters, positions, latest) { mutableStateOf<Map<String?, CatalogCounts>?>(null) }
    LaunchedEffect(chapters, positions, latest) {
        counts = withContext(Dispatchers.Default) {
            val total = CatalogCounts()
            val groups = linkedMapOf<String?, CatalogCounts>(null to total)
            chapters.forEachIndexed { index, chapter ->
                if (index % 64 == 0) ensureActive()
                val saved = ChapterKeys(chapter).progress(positions, latest)
                total.include(chapter, saved)
                groups.getOrPut(chapter.group) { CatalogCounts() }.include(chapter, saved)
            }
            groups
        }
    }
    val available = counts ?: return
    var selected by remember(chapters) { mutableStateOf<String?>(null) }
    val shown = available[selected] ?: return
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (available.size > 2) {
            val labels = remember(available) { available.keys.toList() }
            LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                groupItems(labels, key = { if (it == null) "all" else "group:$it" }) { group ->
                    val chosen = group == selected
                    TextButton(onClick = { selected = group },
                        modifier = Modifier.heightIn(min = 48.dp).semantics { stateDescription = if (chosen) "已选中" else "未选中" },
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text(group?.let(::chapterGroupLabel) ?: "全部分组", maxLines = 1,
                            color = if (chosen) colors.primary else colors.onSurfaceVariant,
                            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
        Text(mangaNumberText("已读完 ${shown.finished} / ${shown.total} 章"), style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface)
        // Keep the original chapter order. A long directory gets at most 40 equal-index intervals.
        val bands = remember(shown) {
            val count = minOf(40, shown.total)
            List(count) { index ->
                val start = index * shown.total / count
                val end = (index + 1) * shown.total / count
                var sum = 0f
                for (i in start until end) sum += shown.segments[i]
                sum / (end - start)
            }
        }
        val motion = LocalMotionEnabled.current
        val arrival = remember(shown) { androidx.compose.animation.core.Animatable(if (motion) 0f else 1f) }
        LaunchedEffect(arrival, motion) {
            if (motion) arrival.animateTo(1f, tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
            else arrival.snapTo(1f)
        }
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(24.dp)) {
            val span = size.width / bands.size
            val width = (span - 2.dp.toPx()).coerceIn(span * .55f, span)
            val corner = androidx.compose.ui.geometry.CornerRadius(minOf(width / 2, 3.dp.toPx()))
            bands.forEachIndexed { index, fraction ->
                val left = span * (if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl)
                    bands.lastIndex - index else index) + (span - width) / 2f
                val h = size.height * fraction * arrival.value
                drawRoundRect(colors.surfaceVariant, androidx.compose.ui.geometry.Offset(left, 0f),
                    androidx.compose.ui.geometry.Size(width, size.height), corner)
                if (h > 0f) drawRoundRect(colors.primary, androidx.compose.ui.geometry.Offset(left, size.height - h),
                    androidx.compose.ui.geometry.Size(width, h), corner)
            }
        }
        Text(mangaNumberText("在读 ${shown.started} 章 · 未读 ${shown.total - shown.finished - shown.started} 章 · 按已载入目录统计"),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        androidx.compose.runtime.key(shown) {
            shown.lastOpen?.let { record ->
                TextButton(enabled = enabled, onClick = { onResume(record) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("接着读 · " + record.phoneResumeLocation(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            shown.firstUnread?.let { chapter ->
                TextButton(enabled = enabled, onClick = { onUnread(chapter) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("首个未读 · " + chapter.title.ifBlank { "打开章节" }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private data class ChapterLanding(val index: Int, val chapterId: String, val revision: Int)

private class ChapterRun(val chapters: List<Chapter>, val volume: Boolean)

/** Choose one stable title grid for a group, shared by detail and the reader. */
internal fun chapterTitlesNeedRoom(chapters: Sequence<Chapter>): Boolean {
    var count = 0
    var descriptive = 0
    for (chapter in chapters) {
        count++
        if (chapter.title.length > 7) descriptive++
    }
    return descriptive > 0 && descriptive * 4 >= count
}

/** Split once per catalogue change. Spans, content types and tiles all use the same classification. */
private fun chapterRuns(chapters: List<Chapter>): List<ChapterRun> = buildList {
    if (chapters.isEmpty()) return@buildList
    var start = 0
    var volume = isVolumeChapter(chapters.first())
    for (index in 1 until chapters.size) {
        val chapter = chapters[index]
        val nextVolume = isVolumeChapter(chapter)
        if (nextVolume != volume || chapter.group != chapters[start].group) {
            add(ChapterRun(chapters.subList(start, index), volume))
            start = index
            volume = nextVolume
        }
    }
    add(ChapterRun(chapters.subList(start, chapters.size), volume))
}

/**
 * Group panes share one fixed toolbar. Changing download mode never inserts a row
 * or shifts chapters, and each pane owns its grid while a group change animates.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DetailCatalog(
    mangaId: String,
    chapters: List<Chapter>,
    downloaded: Map<String, DownloadEntry>,
    progress: ReadingProgress?,
    chapterPositions: Map<String, ReadingProgress>?,
    loading: Boolean,
    error: String?,
    active: Boolean,
    onScrollTarget: (LazyGridState) -> Unit,
    onRetry: () -> Unit,
    onRead: (Chapter) -> Unit,
    onContinue: (ReadingProgress) -> Unit,
    onReadDownloaded: (DownloadEntry, Boolean) -> Unit,
    onRestart: (Chapter) -> Unit,
    onDownload: (Chapter, Rect?) -> Unit,
    loadVolumeCover: suspend (Chapter, Boolean) -> Page,
    volumeImageHeaders: (Chapter) -> Map<String, String>,
    bottomPadding: Dp = 16.dp,
    downloadMode: Boolean,
    backdrop: HazeState,
    onReadVariant: (Chapter, ChapterVariant) -> Unit = { chapter, _ -> onRead(chapter) },
    onSetPreferredSource: (String) -> Unit = {},
    onClearChapterSource: (Chapter) -> Unit = {},
    onSplitVariant: (Chapter, ChapterVariant) -> Unit = { _, _ -> },
    onRelinkVariant: (Chapter, ChapterVariant, Chapter) -> Unit = { _, _, _ -> },
    sourceLoading: Boolean = false,
    sourceError: String? = null,
    onCancelSourceSelection: () -> Unit = {},
    repository: MangaRepository? = null,
    locateRevision: Int = 0,
    liveLocateRevision: () -> Int = { locateRevision },
    onLocate: () -> Unit = {},
    onLocateSources: (() -> Unit)? = null,
    desktopFindRequest: Int = 0,
    onOpenMobileSearch: () -> Unit = {},
    onMobileSearchVisibility: (Boolean) -> Unit = {},
    compactSearch: Boolean = false,
    onBatchDownload: ((List<Chapter>) -> Unit)? = null,
    preferredChapterId: String? = null,
    preferredResumeRowKey: String? = null,
    preparations: Map<String, ChapterPreparationState> = emptyMap(),
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val android = platformKind == PlatformKind.ANDROID
    val groups = remember(chapters) { chapters.groupingBy(Chapter::group).eachCount() }
    val emptyCatalog = chapters.isEmpty()
    val catalogFailure = error?.let(::detailCatalogFailureLabel)
    var reversed by rememberSaveable(mangaId) { mutableStateOf(false) }
    var chosenGroup by rememberSaveable(mangaId) { mutableStateOf<String?>(null) }
    var groupVisit by rememberSaveable(mangaId) { mutableIntStateOf(0) }
    var appliedLocate by rememberSaveable(mangaId) { mutableIntStateOf(0) }
    var locateSupersededBySearch by rememberSaveable(mangaId) { mutableStateOf<Int?>(null) }
    var chapterQuery by rememberSaveable(mangaId) { mutableStateOf("") }
    var mobileSearch by rememberSaveable(mangaId) { mutableStateOf(false) }
    if (!desktop && mobileSearch) DisposableEffect(mangaId) {
        onMobileSearchVisibility(true)
        onDispose { onMobileSearchVisibility(false) }
    }
    var mobileFindRequest by rememberSaveable(mangaId) { mutableIntStateOf(0) }
    var firstMatchFocus by remember(mangaId) { mutableStateOf<String?>(null) }
    var returnFocus by rememberSaveable(mangaId) { mutableStateOf<String?>(null) }
    var restoredFocus by remember(mangaId) { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val keyboardInput = rememberKeyboardNavigation()
    val restoreKeyboardFocus = keyboardInput()
    val locateFromKeyboard = remember(mangaId, locateRevision) { keyboardInput() }
    val search = chapterQuery.trim().takeIf { desktop || mobileSearch }.orEmpty()
    var filterOpen by rememberSaveable(mangaId) { mutableStateOf(false) }
    val canShowFilters = if (desktop) filterOpen || search.isNotEmpty() else mobileSearch
    // A reading state is a query in its own right. Blank text never needs a title index.
    var readingFilter by rememberSaveable(mangaId, canShowFilters) { mutableStateOf(CatalogReading.ALL) }
    val appliedFilter = if (canShowFilters) readingFilter else CatalogReading.ALL
    val searching = search.isNotEmpty() || appliedFilter != CatalogReading.ALL
    val textMatches = rememberMatchingChapters(chapters, search)
    val found = if (search.isEmpty() && canShowFilters) chapters else textMatches
    // Transfer byte and page updates do not invalidate the directory. Membership is keyed by
    // the exact stored edition; a merged chapter is shown once even with two local sources.
    val completeIds = remember(downloaded) {
        downloaded.asSequence().filter { it.value.status == DownloadStatus.COMPLETED }.mapTo(hashSetOf()) { it.key }
    }
    val filters = remember(chapterPositions != null, completeIds.isNotEmpty(), appliedFilter) {
        CatalogReading.entries.filter { option ->
            option == CatalogReading.ALL || option == appliedFilter ||
                if (option == CatalogReading.DOWNLOADED) completeIds.isNotEmpty() else chapterPositions != null
        }
    }
    val canFilterReading = canShowFilters && filters.size > 1
    val waitingForHistory = appliedFilter != CatalogReading.ALL && appliedFilter != CatalogReading.DOWNLOADED &&
        chapterPositions == null
    val buckets = if (canFilterReading) rememberChapterBuckets(found, chapterPositions, progress, completeIds) else null
    fun rowsFor(option: CatalogReading) = when {
        option == CatalogReading.ALL || found.isNullOrEmpty() -> found
        option != CatalogReading.DOWNLOADED && chapterPositions == null -> null
        else -> buckets?.readingRows(option)
    }
    val matches = rowsFor(appliedFilter)
    fun openKey(match: Chapter?): Any? = when {
        match == null -> null
        appliedFilter == CatalogReading.DOWNLOADED -> ChapterKeys(match).completed(downloaded)?.let(::DownloadRunIdentity)
        else -> match
    }
    val searchResults = if (searching) matches.orEmpty() else emptyList()
    val firstMatch = if (reversed) searchResults.lastOrNull() else searchResults.firstOrNull()
    fun toggleOrder() {
        firstMatchFocus = null
        restoredFocus = null
        reversed = !reversed
    }
    fun chooseReadingFilter(filter: CatalogReading) {
        firstMatchFocus = null
        restoredFocus = null
        // An explicit status continues to apply to the whole catalogue after clearing text.
        if (desktop && filter != CatalogReading.ALL) filterOpen = true
        readingFilter = filter
    }
    fun editSearch(value: String) {
        firstMatchFocus = null
        restoredFocus = null
        chapterQuery = value
    }
    fun closeSearch() {
        editSearch("")
        readingFilter = CatalogReading.ALL
        filterOpen = false
        mobileSearch = false
        if (!desktop) keyboard?.hide()
        focus.clearFocus()
    }
    fun recordReturnFocus(chapter: Chapter) {
        returnFocus = if (keyboardInput()) chapter.logicalId.ifBlank { chapter.id } else null
    }
    fun readChapter(chapter: Chapter) {
        if (!active) return
        recordReturnFocus(chapter)
        if (!desktop && mobileSearch) keyboard?.hide()
        if (appliedFilter == CatalogReading.DOWNLOADED) {
            ChapterKeys(chapter).completed(downloaded)?.let { onReadDownloaded(it, false) }
        } else onRead(chapter)
    }
    LaunchedEffect(active, restoreKeyboardFocus) {
        if (active) {
            if (!restoreKeyboardFocus) firstMatchFocus = null
            restoredFocus = returnFocus.takeIf { restoreKeyboardFocus }
            returnFocus = null
        }
    }
    // An explicitly adopted chapter can be a resume destination without any local read pages.
    val resumeId = preferredChapterId ?: progress?.chapterId
    val locateLabel = if (preferredChapterId != null) "续读章节" else "上次阅读"
    fun ownsLocate() = !android ||
        (locateRevision == liveLocateRevision() && locateSupersededBySearch != locateRevision)
    val locatePending = locateRevision != appliedLocate && resumeId != null && ownsLocate()
    LaunchedEffect(locateRevision, locatePending) {
        if (locatePending && ownsLocate() && (searching || mobileSearch || filterOpen)) closeSearch()
    }
    val locateChapter = remember(chapters, resumeId, locatePending, preferredResumeRowKey) {
        if (!locatePending || resumeId == null) null
        else if (preferredResumeRowKey != null)
            chapters.firstOrNull { it.logicalId.ifBlank { it.id } == preferredResumeRowKey }
        else chapters.firstOrNull { it.id == resumeId }
            ?: chapters.firstOrNull { chapter -> chapter.variants.any { it.storageId == resumeId } }
    }
    // A temporarily empty directory must not clear a restored group or its scroll position.
    val group = locateChapter?.group ?: chosenGroup?.takeIf { groups.isEmpty() || it in groups }
    val scope = remember(chapters, group, searching, searchResults) {
        if (searching) searchResults else if (group == null) chapters else chapters.filter { it.group == group }
    }
    val canBatch = downloadMode && onBatchDownload != null && (desktop || chapters.size > 1)
    fun openBatch() {
        if (!active || scope.isEmpty()) return
        if (!desktop) keyboard?.hide()
        focus.clearFocus()
        onBatchDownload?.invoke(scope)
    }
    var shownError by remember { mutableStateOf<String?>(null) }
    var selectedChapterId by rememberSaveable(mangaId) { mutableStateOf<String?>(null) }
    var selectedChapterAnchor by remember(mangaId) { mutableStateOf<Rect?>(null) }
    fun openActions(chapter: Chapter, anchor: Rect?) {
        selectedChapterId = chapter.id
        selectedChapterAnchor = anchor
    }
    var closingChapter by remember(mangaId) { mutableStateOf<Chapter?>(null) }
    var pendingSourceChapter by remember(mangaId) { mutableStateOf<Chapter?>(null) }
    var sourceChapter by remember(mangaId) { mutableStateOf<Chapter?>(null) }
    var sourceAnchor by remember(mangaId) { mutableStateOf<Rect?>(null) }
    var sourcePresent by remember(mangaId) { mutableStateOf(false) }
    var sourceCloseRequested by remember(mangaId) { mutableStateOf(false) }
    SearchLayerBackHandler(active && !sourcePresent && selectedChapterId == null && (mobileSearch || desktop && (searching || filterOpen))) { closeSearch() }
    LaunchedEffect(active, chapters, sourceLoading) {
        val selected = sourceChapter
        val current = selected?.let { original ->
            chapters.firstOrNull { it.logicalId.ifBlank { it.id } == original.logicalId.ifBlank { original.id } }
        }
        if (selected != null && (!active || (!sourceLoading && current != null && current.id != selected.id))) {
            sourceCloseRequested = true
        }
    }
    // Each book observes only its own cover state; completing one image does not invalidate its siblings.
    val volumeCovers = remember(mangaId) { linkedMapOf<String, MutableState<VolumeCoverState>>() }
    val coverPermits = remember(mangaId) { if (desktop) null else Semaphore(2) }

    val motion = LocalMotionEnabled.current
    val showBusy = rememberDelayedBusy(loading)
    Column(Modifier.fillMaxSize().dismissSearchKeyboardOnScroll(active && mobileSearch && !sourcePresent)) {
        if (desktop) BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, bottom = 5.dp)) {
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val canRevealFilters = search.isEmpty() && chapters.size > 1 &&
                (chapterPositions != null || completeIds.isNotEmpty() || filterOpen)
            val showOrder = chapters.size > 1
            val roomy = maxWidth >= 390.dp * fontScale + (if (canRevealFilters) 48.dp else 0.dp) +
                (if (showOrder) 80.dp else 0.dp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val single = searchResults.singleOrNull()?.takeUnless { downloadMode }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    ChapterSearchField(chapterQuery, ::editSearch, desktopFindRequest,
                        active && !sourcePresent, Modifier.widthIn(max = 440.dp * fontScale).fillMaxWidth()
                            .onPreviewKeyEvent { event ->
                                val match = firstMatch
                                if (event.key == Key.DirectionDown && active && !sourcePresent && match != null) {
                                    if (event.type == KeyEventType.KeyDown) firstMatchFocus = match.id
                                    true
                                } else false
                            },
                        onOpenMatch = single?.let { match -> { readChapter(match) } }, showFindShortcut = roomy,
                        openMatchKey = openKey(single), acceptNumpadEnter = true)
                }
                if (showOrder) ChapterOrderControl(reversed, active && !sourcePresent, compact = !roomy, onToggle = ::toggleOrder)
                if (canRevealFilters) DetailAction(Icons.Outlined.Tune,
                    if (filterOpen) "收起阅读筛选" else "按阅读状态筛选全部章节",
                    selected = filterOpen, enabled = active && !sourcePresent) {
                    if (filterOpen) closeSearch() else filterOpen = true
                }
                if (searching && matches != null && !canBatch) Text("${searchResults.size} 章", color = DetailMuted,
                    style = MaterialTheme.typography.labelSmall)
                if (resumeId != null) {
                    if (roomy) TextButton(onClick = onLocate, enabled = active && !sourcePresent,
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.Outlined.MyLocation, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(locateLabel, style = MaterialTheme.typography.labelMedium)
                    } else DetailAction(Icons.Outlined.MyLocation, "定位$locateLabel",
                        enabled = active && !sourcePresent, onClick = onLocate)
                }
            }
        }
        if (desktop && canBatch) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(when {
                    matches == null -> "正在查找"
                    searching && search.isEmpty() -> "全目录 · ${appliedFilter.label} ${scope.size} 章"
                    searching -> "搜索结果 · ${scope.size} 章"
                    else -> "${group?.let(::chapterGroupLabel) ?: "全部章节"} · ${scope.size} 章"
                }, Modifier.weight(1f), color = DetailSecondary, style = MaterialTheme.typography.labelMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = ::openBatch, enabled = active && !sourcePresent && scope.isNotEmpty()) {
                    Text("多选下载", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (groups.size > 1 && !searching || !desktop && (mobileSearch || chapters.size > 1 || resumeId != null)) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val compact = maxWidth < 344.dp * scale
                val iconOnlySearch = maxWidth < 232.dp * scale
                val useGroupRow = !desktop && groups.size > 1 && !mobileSearch &&
                    maxWidth < 128.dp * scale + 96.dp + (if (resumeId == null) 0.dp else 48.dp) +
                    (if (canBatch) 76.dp * scale else 0.dp)
                val canAct = active && !sourcePresent
                val groupPicker: @Composable (Modifier) -> Unit = { placement ->
                    ChapterGroups(groups, chapters.size, group, canAct, {
                        if (group != it) groupVisit++
                        appliedLocate = locateRevision
                        chosenGroup = it
                    }, placement)
                }
                val openSearch: () -> Unit = {
                    if (android) locateSupersededBySearch = liveLocateRevision()
                    onOpenMobileSearch()
                    mobileSearch = true
                    mobileFindRequest++
                }
                Column(Modifier.fillMaxWidth()) {
                    if (useGroupRow) groupPicker(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth().heightIn(min = if (desktop) 44.dp else 48.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (desktop) {
                            groupPicker(Modifier.weight(1f))
                        } else if (mobileSearch) {
                            val single = searchResults.singleOrNull()?.takeIf { !downloadMode && search.isNotEmpty() }
                            ChapterSearchField(chapterQuery, ::editSearch, mobileFindRequest, canAct,
                                Modifier.weight(1f), showKeyboardOnOpen = true,
                                onOpenMatch = single?.let { match -> { readChapter(match) } }, openMatchKey = openKey(single),
                                submitSingleMatch = true)
                            if (searching && matches != null && !canBatch && !compact) Text("${searchResults.size} 章",
                                style = MaterialTheme.typography.labelSmall, color = DetailMuted)
                            if (!compact && chapters.size > 1)
                                ChapterOrderControl(reversed, canAct, compact = true, onToggle = ::toggleOrder)
                        } else {
                            val inlineGroups = groups.size > 1 && !useGroupRow
                            if (inlineGroups) groupPicker(Modifier.weight(1f))
                            if (chapters.size > 1) {
                                if (inlineGroups || canBatch && compact || iconOnlySearch)
                                    DetailAction(Icons.Outlined.Search, "查找章节", enabled = canAct, onClick = openSearch)
                                else TextButton(onClick = openSearch, enabled = canAct,
                                    modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Icon(Icons.Outlined.Search, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("查找章节", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                            }
                            if (!inlineGroups) Spacer(Modifier.weight(1f))
                            if (chapters.size > 1) ChapterOrderControl(reversed, canAct,
                                compact = inlineGroups || compact && (canBatch || resumeId != null), onToggle = ::toggleOrder)
                            if (resumeId != null) {
                                if (!inlineGroups && !canBatch && !compact) {
                                    TextButton(onClick = onLocate, enabled = canAct,
                                        modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Icon(Icons.Outlined.MyLocation, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(locateLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                    }
                                } else DetailAction(Icons.Outlined.MyLocation, "定位$locateLabel", enabled = canAct, onClick = onLocate)
                            }
                        }
                        if (!desktop && canBatch) {
                            TextButton(onClick = ::openBatch, enabled = canAct && scope.isNotEmpty(),
                                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "多选下载，共 ${scope.size} 章" },
                                contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text(when {
                                    compact -> "多选"
                                    searching && matches != null -> "多选 · ${scope.size}"
                                    else -> "多选下载"
                                }, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                        }
                        if (!desktop && mobileSearch) DetailAction(Icons.Outlined.Close, "收起章节搜索",
                            enabled = canAct, onClick = ::closeSearch)
                    }
                }
            }
        }
        if (canFilterReading && !emptyCatalog && (!compactSearch || appliedFilter != CatalogReading.ALL)) {
            val counts = filters.map { rowsFor(it)?.size }
            CollectionTabs(labels = filters.map { it.label }, selected = filters.indexOf(appliedFilter),
                onSelect = { index -> chooseReadingFilter(filters[index]) }, enabled = active && !sourcePresent,
                counts = counts.takeIf { null !in it }?.filterNotNull(), unit = "章",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        }
        if (locatePending && locateChapter == null && !loading && !sourceLoading) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("当前目录没有对应的续读章节", Modifier.weight(1f), color = DetailMuted, fontSize = 12.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!emptyCatalog) {
                    if (onLocateSources != null) DetailAction(Icons.Outlined.Public, "查看可用来源",
                        enabled = active, onClick = onLocateSources)
                    DetailAction(Icons.Outlined.Refresh, "重查续读章节", enabled = active, onClick = onRetry)
                }
                DetailAction(Icons.Outlined.Close, "关闭定位提示", enabled = active,
                    onClick = { appliedLocate = locateRevision })
            }
        }
        if (catalogFailure != null && !emptyCatalog) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
            DetailAction(Icons.Outlined.Info, "目录加载提示", enabled = active && !sourcePresent,
                onClick = { shownError = catalogFailure })
            DetailAction(Icons.Outlined.Refresh, "重新加载目录", enabled = active && !sourcePresent && !loading,
                onClick = onRetry)
        }
        Box(Modifier.fillMaxWidth().height(2.dp).padding(horizontal = 16.dp)) {
            if (showBusy && motion) LinearProgressIndicator(
                modifier = Modifier.fillMaxSize(), color = DetailSecondary, trackColor = Color.Transparent)
            else if (showBusy) Spacer(Modifier.fillMaxSize().background(DetailSecondary.copy(alpha = .48f)).semantics {
                contentDescription = "正在读取章节"
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            })
        }
        MotionTabContent(
            selected = group, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentKey = { if (it == null) "all" else "group:$it" },
            order = { if (it == null) 0 else groups.keys.indexOf(it) + 1 },
        ) { targetGroup ->
            val paneActive = active && targetGroup == group && !sourcePresent
            val originalPosition = rememberLazyGridState()
            val reversePosition = rememberLazyGridState()
            val catalogPosition = if (reversed) reversePosition else originalPosition
            val grid = if (!searching) catalogPosition else androidx.compose.runtime.key(search, reversed) {
                val all = rememberLazyGridState()
                val unread = rememberLazyGridState()
                val started = rememberLazyGridState()
                val finished = rememberLazyGridState()
                val downloadedPosition = rememberLazyGridState()
                when (appliedFilter) {
                    CatalogReading.ALL -> all
                    CatalogReading.NEW -> unread
                    CatalogReading.STARTED -> started
                    CatalogReading.FINISHED -> finished
                    CatalogReading.DOWNLOADED -> downloadedPosition
                }
            }
            var landing by remember(grid) { mutableStateOf<ChapterLanding?>(null) }
            val locateLight = remember(grid) { Animatable(0f) }
            val locateInk = MaterialTheme.colorScheme.primary
            LaunchedEffect(landing, paneActive, motion) {
                val destination = landing ?: return@LaunchedEffect
                if (!paneActive) { landing = null; return@LaunchedEffect }
                try {
                    locateLight.snapTo(0f)
                    val layout = grid.layoutInfo
                    val visible = layout.visibleItemsInfo
                    val target = visible.firstOrNull { it.index == destination.index }
                    val inView = target != null && target.offset.y >= layout.viewportStartOffset &&
                        target.offset.y + target.size.height <= layout.viewportEndOffset
                    if (!inView) {
                        val reach = visible.size
                        val near = visible.isNotEmpty() && destination.index in
                            (visible.first().index - reach)..(visible.last().index + reach)
                        if (motion && near) grid.animateScrollToItem(destination.index)
                        else grid.scrollToItem(destination.index)
                    }
                    locateLight.snapTo(1f)
                    if (motion) locateLight.animateTo(0f, tween(640, easing = MangaMotion.ExitEasing))
                    else delay(420)
                } finally {
                    if (landing == destination) landing = null
                }
            }
            LaunchedEffect(firstMatchFocus, paneActive) {
                if (paneActive && searching && firstMatchFocus != null && firstMatchFocus == firstMatch?.id)
                    grid.scrollToItem(0)
            }
            SideEffect {
                if (paneActive) onScrollTarget(grid)
            }
            val visibleChapters = remember(chapters, targetGroup, group, searching, scope, reversed) {
                val native = if (targetGroup == group || searching) scope
                    else if (targetGroup == null) chapters else chapters.filter { it.group == targetGroup }
                if (reversed) native.asReversed() else native
            }
            // Comments/reader restoration keeps this visit; even a quick A→B→A is a new visit.
            var appliedVisit by rememberSaveable(mangaId) { mutableIntStateOf(groupVisit) }
            LaunchedEffect(paneActive) { if (!paneActive) grid.stopScroll() }
            if (visibleChapters.isEmpty()) {
                Box(Modifier.fillMaxSize()
                    .scrollable(rememberScrollableState { 0f }, Orientation.Vertical, enabled = paneActive),
                    contentAlignment = Alignment.Center) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(when {
                            loading && emptyCatalog -> "正在读取章节"
                            catalogFailure != null && emptyCatalog -> catalogFailure
                            waitingForHistory && !found.isNullOrEmpty() -> "阅读记录尚未载入，暂时无法筛选“${appliedFilter.label}”"
                            matches == null -> "正在查找章节"
                            !found.isNullOrEmpty() && appliedFilter != CatalogReading.ALL ->
                                "匹配的 ${found.size} 章里没有“${appliedFilter.label}”章节"
                            searching && !emptyCatalog -> "没找到对应章节。可搜标题，或用 12-20、23 查多段。"
                            else -> "暂无章节"
                        }, color = DetailMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
                        if (!found.isNullOrEmpty() && (matches != null || waitingForHistory) && appliedFilter != CatalogReading.ALL) {
                            TextButton(onClick = {
                                if (search.isEmpty()) closeSearch() else chooseReadingFilter(CatalogReading.ALL)
                            }, enabled = paneActive, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(if (search.isEmpty()) "返回原目录" else "显示全部匹配章节")
                            }
                        } else if (searching && matches != null && !emptyCatalog) {
                            TextButton(onClick = ::closeSearch, enabled = paneActive) {
                                Text("返回原目录")
                            }
                        }
                        if (emptyCatalog && !loading) {
                            val enabled = paneActive && !sourceLoading
                            val colors = ButtonDefaults.textButtonColors(contentColor = DetailForeground,
                                disabledContentColor = DetailMuted)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                                if (onLocateSources != null) TextButton(onClick = onLocateSources,
                                    modifier = Modifier.heightIn(min = 44.dp), enabled = enabled, colors = colors) {
                                    Text("查看来源")
                                }
                                TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 44.dp),
                                    enabled = enabled, colors = colors) {
                                    Text("重试目录")
                                }
                            }
                        }
                    }
                }
            } else {
                val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val showGroup = !searching && targetGroup == null && groups.size > 1
                // Source groups are consecutive. Keep that exact order and give each run
                // its own grid row so a book cover never stretches a normal chapter row.
                val runs = remember(visibleChapters, searching) {
                    // Match the reader's searchable directory. No volume image requests while typing.
                    if (searching) listOf(ChapterRun(visibleChapters, volume = false))
                    else chapterRuns(visibleChapters)
                }
                // Number-only chapters stay dense. Calculate once for the displayed
                // group so scrolling, reordering and late progress never resize rows.
                val longTitles = remember(runs, desktop, searching) {
                    !desktop && !searching && chapterTitlesNeedRoom(
                        runs.asSequence().filterNot { it.volume }.flatMap { it.chapters.asSequence() })
                }
                val tileHeight = ((if (desktop || longTitles) 60f else 40f) * fontScale + 8f).dp
                val locateIndex = remember(runs, targetGroup, showGroup, locateChapter?.id) {
                    if (locateChapter == null || targetGroup != locateChapter.group) null else {
                        var itemIndex = 0
                        var found: Int? = null
                        for ((runIndex, block) in runs.withIndex()) {
                            val run = block.chapters
                            if (runIndex > 0 || showGroup && !isDefaultChapterGroup(run.first().group)) itemIndex++
                            val index = run.indexOfFirst { it.id == locateChapter.id }
                            if (index >= 0) { found = itemIndex + index; break }
                            itemIndex += run.size
                        }
                        found
                    }
                }
                LaunchedEffect(paneActive, groupVisit, locateRevision, locateIndex, searching) {
                    if (!paneActive || searching) return@LaunchedEffect
                    if (locateIndex != null && locateChapter != null && appliedLocate != locateRevision && ownsLocate()) {
                        landing = ChapterLanding(locateIndex, locateChapter.id, locateRevision)
                        chosenGroup = targetGroup
                        appliedVisit = groupVisit
                        appliedLocate = locateRevision
                    } else if (appliedVisit != groupVisit) {
                        grid.scrollToItem(0)
                        appliedVisit = groupVisit
                    }
                }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    // Volumes keep their own density even when chapter names wrap.
                    val gridWidth = (maxWidth - (if (desktop) 12.dp else 0.dp)).coerceAtLeast(1.dp)
                    val chapterColumns = when {
                        searching -> if (mediaSearchFitsTwoColumns(gridWidth, maxHeight, fontScale)) 2 else 1
                        desktop -> MangaLayout.columns(gridWidth, 3, 235.dp * fontScale, 16.dp, 16.dp)
                        longTitles -> MangaLayout.columns(gridWidth, 3, 132.dp * fontScale, 6.dp, 16.dp)
                        else -> MangaLayout.columns(gridWidth, 4, 72.dp * fontScale, 6.dp, 16.dp)
                    }
                    val volumeColumns = when {
                        searching -> 1
                        desktop -> MangaLayout.columns(gridWidth, 6, 132.dp * fontScale, 16.dp, 16.dp)
                        else -> MangaLayout.columns(gridWidth, 4, 64.dp * fontScale, 6.dp, 16.dp)
                    }
                    // Separate book/text densities share one scroll state and full-width group breaks.
                    val gridUnits = detailCatalogGridUnits(chapterColumns, volumeColumns)
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridUnits),
                        state = grid, userScrollEnabled = paneActive,
                        modifier = Modifier.fillMaxSize().padding(end = if (desktop) 12.dp else 0.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 5.dp, bottom = bottomPadding),
                        horizontalArrangement = Arrangement.spacedBy(if (desktop) 16.dp else 6.dp),
                        // Reading and source marks share the compact secondary line.
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        runs.forEachIndexed { runIndex, block ->
                            val run = block.chapters
                            if (showGroup && (runIndex > 0 || !isDefaultChapterGroup(run.first().group))) item(key = "group:$runIndex:${run.first().group}",
                                span = { GridItemSpan(maxLineSpan) }, contentType = "group") {
                                val heading = chapterGroupLabel(run.first().group)
                                if (desktop) Row(Modifier.fillMaxWidth().padding(top = if (runIndex == 0) 4.dp else 14.dp,
                                    bottom = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(heading, Modifier.weight(1f, fill = false).alignByBaseline(), color = DetailForeground,
                                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(run.size.toString() + if (block.volume) " 册" else " 章",
                                        Modifier.alignByBaseline(), style = mangaMetricValueStyle(12.sp, 16.sp), color = DetailMuted)
                                } else Text(heading, color = DetailSecondary,
                                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = if (runIndex == 0) 3.dp else 14.dp, bottom = 5.dp))
                            }
                            if (!showGroup && runIndex > 0) item(key = "run-break:$runIndex",
                                span = { GridItemSpan(maxLineSpan) }, contentType = "run-break") { Spacer(Modifier.height(4.dp)) }
                            items(run, key = { it.logicalId.ifBlank { it.id } },
                                span = { GridItemSpan(gridUnits / (if (block.volume) volumeColumns else chapterColumns)) },
                                contentType = { if (block.volume) "volume" else if (searching) "result" else "chapter" }) { chapter ->
                                val downloadAnchor = remember(chapter.logicalId, chapter.id) { PopupAnchor() }
                                val rowKey = chapter.logicalId.ifBlank { chapter.id }
                                val focusTarget = if (restoreKeyboardFocus) remember(chapter.id) { FocusRequester() } else null
                                val landingFocus = locateFromKeyboard && landing?.revision == locateRevision &&
                                    landing?.chapterId == chapter.id
                                val takeFocus = restoreKeyboardFocus && paneActive &&
                                    (firstMatchFocus == chapter.id || restoredFocus == rowKey || landingFocus)
                                if (takeFocus && focusTarget != null) LaunchedEffect(focusTarget) {
                                    withFrameNanos { }
                                    if (!keyboardInput()) return@LaunchedEffect
                                    focusTarget.requestFocus()
                                    if (firstMatchFocus == chapter.id) firstMatchFocus = null
                                    if (restoredFocus == rowKey) restoredFocus = null
                                }
                                val downloadAnchorModifier = downloadAnchor.modifier
                                    .then(if (focusTarget != null) Modifier.focusRequester(focusTarget) else Modifier)
                                    .then(if (landing?.chapterId != chapter.id) Modifier else Modifier.drawWithContent {
                                        drawContent()
                                        val inset = 4.dp.toPx()
                                        drawRoundRect(locateInk.copy(alpha = .17f * locateLight.value),
                                            topLeft = Offset(0f, inset),
                                            size = Size(size.width, (size.height - inset * 2f).coerceAtLeast(0f)),
                                            cornerRadius = CornerRadius(10.dp.toPx()))
                                    })
                                val keys = remember(chapter) { ChapterKeys(chapter) }
                                val localEdition = appliedFilter == CatalogReading.DOWNLOADED
                                val entry = if (localEdition) keys.completed(downloaded) else keys.download(downloaded)
                                val current = if (localEdition) entry != null && entry.chapter.id == (preferredChapterId ?: progress?.chapterId)
                                    else if (preferredResumeRowKey != null) rowKey == preferredResumeRowKey
                                    else if (preferredChapterId != null) chapter.id == preferredChapterId else keys.contains(progress)
                                val saved = if (localEdition) entry?.let { keys.localProgress(it, chapterPositions, progress) }
                                    else keys.progress(chapterPositions, progress)
                                val preparation = if (localEdition) null else keys.preparation(preparations, entry)
                                val alternateDownload = if (localEdition && entry != null && entry.chapter.id != chapter.id)
                                    "已下载 · " + sourceDisplayName(entry.chapter.sourceId)
                                    else keys.alternateDownloadLabel(downloaded, preparations, entry, downloadMode)
                                androidx.compose.runtime.key(if (localEdition) entry?.let(::DownloadRunIdentity) else chapter.id) {
                                    if (block.volume) {
                                        val coverState = remember(mangaId, chapter.id) {
                                            val retained = volumeCovers.remove(chapter.id) ?: mutableStateOf(VolumeCoverState())
                                            volumeCovers[chapter.id] = retained
                                            while (volumeCovers.size > 128) volumeCovers.remove(volumeCovers.keys.first())
                                            retained
                                        }
                                        val cover = coverState.value
                                        LaunchedEffect(chapter.id, paneActive, cover.attempt) {
                                            if (!paneActive || cover.page != null || cover.error != null) return@LaunchedEffect
                                            val pending = cover.copy(loading = true)
                                            coverState.value = pending
                                            try {
                                                val page = if (coverPermits == null) loadVolumeCover(chapter, cover.attempt > 0)
                                                else coverPermits.withPermit { loadVolumeCover(chapter, cover.attempt > 0) }
                                                currentCoroutineContext().ensureActive()
                                                if (coverState.value === pending)
                                                    coverState.value = pending.copy(page = page, loading = false)
                                            } catch (cancelled: CancellationException) { throw cancelled }
                                            catch (failure: Exception) {
                                                if (coverState.value === pending)
                                                    coverState.value = pending.copy(loading = false,
                                                        error = failure.message ?: "这一卷封面暂不可用")
                                            } finally {
                                                if (coverState.value === pending)
                                                    coverState.value = VolumeCoverState(attempt = pending.attempt)
                                            }
                                        }
                                        Column(downloadAnchorModifier.padding(bottom = 6.dp)) {
                                            VolumeBookTile(
                                                mangaId = mangaId, chapter = chapter, cover = cover,
                                                imageHeaders = { volumeImageHeaders(chapter) },
                                                entry = entry, preparation = preparation,
                                                alternateDownload = alternateDownload, progress = saved,
                                                progressKnown = chapterPositions != null,
                                                current = current,
                                                downloadMode = downloadMode,
                                                // A completed download may still have other source variants.
                                                enabled = paneActive,
                                                onRead = { readChapter(chapter) }, onDownload = { onDownload(chapter, downloadAnchor.bounds()) },
                                                onActions = { openActions(chapter, downloadAnchor.bounds()) },
                                                sourcesEnabled = paneActive && !sourceLoading && chapter.variants.isNotEmpty(),
                                                onSources = {
                                                    sourceCloseRequested = false
                                                    sourceChapter = chapter; sourceAnchor = downloadAnchor.bounds()
                                                },
                                                onCoverError = {
                                                    if (paneActive && coverState.value === cover)
                                                        coverState.value = cover.copy(error = "封面图片暂不可用")
                                                },
                                                onRetryCover = {
                                                    coverState.value = VolumeCoverState(attempt = cover.attempt + 1)
                                                },
                                                sourceMarks = {
                                                    CatalogSourceEntry(
                                                        chapter, Modifier.fillMaxWidth(),
                                                        enabled = paneActive && !sourceLoading,
                                                        onOpen = { anchor ->
                                                            if (downloadMode) onDownload(chapter, anchor) else {
                                                                sourceCloseRequested = false
                                                                sourceChapter = chapter; sourceAnchor = anchor
                                                            }
                                                        },
                                                    )
                                                },
                                            )
                                        }
                                    } else ChapterTile(
                                        chapter = chapter,
                                        entry = entry, preparation = preparation,
                                        alternateDownload = alternateDownload, progress = saved,
                                        current = current,
                                        searchResult = searching,
                                        longTitles = longTitles,
                                        searchGroup = if (searching && groups.size > 1) chapterGroupLabel(chapter.group) else null,
                                        progressKnown = chapterPositions != null,
                                        downloadMode = downloadMode,
                                        height = tileHeight,
                                        enabled = paneActive, sourceEnabled = paneActive && !sourceLoading,
                                        modifier = downloadAnchorModifier,
                                        onRead = { readChapter(chapter) },
                                        onDownload = { onDownload(chapter, downloadAnchor.bounds()) },
                                        onActions = { openActions(chapter, downloadAnchor.bounds()) },
                                        onSources = { anchor ->
                                            sourceCloseRequested = false
                                            sourceChapter = chapter; sourceAnchor = anchor
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (desktop) DesktopVerticalScrollbar(grid,
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        }
    }

    // Keep the opened message until dismissal finishes, even when retry clears the source error.
    shownError?.let { message ->
        MotionBottomSheet(
            onDismissRequest = { shownError = null },
            backdrop = backdrop, desktopCloseButton = true,
            containerColor = DetailSurface, contentColor = DetailForeground,
        ) { dismiss ->
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
                Text("目录加载提示", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(message, color = DetailSecondary, fontSize = 14.sp, lineHeight = 23.sp,
                    modifier = Modifier.padding(vertical = 16.dp))
                TextButton(onClick = { dismiss(); onRetry() }, enabled = !loading) {
                    Text("重新加载", color = DetailForeground)
                }
            }
        }
    }
    ChapterSourcePicker(
        chapter = sourceChapter, backdrop = backdrop,
        repository = repository, workMangaId = mangaId,
        onDismiss = { sourceChapter = null; sourceAnchor = null; sourceCloseRequested = false },
        onReadVariant = { chapter, variant ->
            if (active) {
                recordReturnFocus(chapter)
                onReadVariant(chapter, variant)
            }
        }, onSetPreferredSource = onSetPreferredSource,
        onClearChapterSource = onClearChapterSource, onSplitVariant = onSplitVariant,
        onRelinkVariant = onRelinkVariant, chapters = chapters, downloaded = downloaded,
        chapterPositions = chapterPositions, anchor = sourceAnchor,
        closeRequested = sourceCloseRequested,
        onCancelSelection = onCancelSourceSelection,
        loading = sourceLoading, error = sourceError, onPresenceChange = { sourcePresent = it },
    )
    // Freeze the exact edition that opened the menu. A default-source change can leave the
    // same logical row on screen, but no old action should silently retarget that new edition.
    val selectedChapter = remember(chapters, selectedChapterId) {
        selectedChapterId?.let { id -> chapters.singleOrNull { it.id == id } }
    }
    val liveSelection by rememberUpdatedState(selectedChapter)
    val liveDirectory by rememberUpdatedState(chapters)
    LaunchedEffect(selectedChapterId, selectedChapter, loading, active) {
        if (!active || !loading && selectedChapter == null && selectedChapterId != null) {
            selectedChapterId = null
            selectedChapterAnchor = null
        }
    }
    (closingChapter ?: selectedChapter)?.let { chapter ->
        val keys = remember(chapter) { ChapterKeys(chapter) }
        val localOnly = appliedFilter == CatalogReading.DOWNLOADED
        val local = keys.completed(downloaded)
        val entry = if (localOnly) local else keys.download(downloaded)
        val saved = (if (localOnly) local?.let { keys.localProgress(it, chapterPositions, progress) }
            else keys.progress(chapterPositions, progress))?.takeIf { it.manga.id == mangaId }
        val status = if (localOnly) local?.let { "已下载 · " + sourceDisplayName(it.chapter.sourceId) }
            else chapterStatus(entry, saved, keys.preparation(preparations, entry),
                keys.alternateDownloadLabel(downloaded, preparations, entry, downloadMode))
        val metadata = listOfNotNull(chapter.group.takeUnless(::isDefaultChapterGroup), status)
            .filter(String::isNotBlank).joinToString(" · ")
        MotionBottomSheet(
            onDismissRequest = {
                selectedChapterId = null
                selectedChapterAnchor = null
                closingChapter = null
                pendingSourceChapter?.takeIf { active }?.let { requested ->
                    liveDirectory.singleOrNull { it.id == requested.id && it.variants.isNotEmpty() }?.let {
                        sourceCloseRequested = false
                        sourceChapter = it
                        sourceAnchor = null
                    }
                }
                pendingSourceChapter = null
            },
            backdrop = backdrop, desktopCloseButton = true,
            containerColor = DetailSurface, contentColor = DetailForeground,
        ) { dismiss ->
            val available = active && selectedChapter == chapter && closingChapter == null
            fun act(showSources: Boolean = false, block: () -> Unit) {
                if (!available || liveSelection != chapter || selectedChapterId != chapter.id) return
                if (showSources) pendingSourceChapter = chapter
                closingChapter = chapter
                selectedChapterId = null
                dismiss()
                block()
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
                Text(chapter.title, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold, color = DetailForeground)
                if (metadata.isNotBlank()) Text(metadata, color = DetailSecondary, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                Spacer(Modifier.height(8.dp))
                val resumePage = saved?.let(::detailReadingPage)
                val primary = when {
                    resumePage != null -> "继续阅读 · 第 ${resumePage} 页"
                    localOnly -> if (local == null) "下载已变化" else "阅读已下载版本"
                    isVolumeChapter(chapter) -> "阅读这一卷"
                    else -> "阅读这一章"
                }
                androidx.compose.runtime.key(saved?.chapterId, resumePage, local?.let(::DownloadRunIdentity)) {
                    ChapterMenuAction(Icons.Filled.PlayArrow, primary, available && (!localOnly || local != null), primary = true) {
                        act {
                            if (!localOnly && saved != null && resumePage != null) {
                                recordReturnFocus(chapter)
                                keyboard?.hide()
                                onContinue(saved)
                            } else readChapter(chapter)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (saved != null && resumePage != null && (resumePage > 1 || !localOnly && saved.chapterId != chapter.id))
                        ChapterMenuAction(Icons.Outlined.RestartAlt,
                            if (localOnly || saved.chapterId == chapter.id) "从本章开头读" else "从当前来源开头读", available) {
                            act {
                                recordReturnFocus(chapter)
                                keyboard?.hide()
                                if (localOnly && local != null) onReadDownloaded(local, true) else onRestart(chapter)
                            }
                        }
                    if (!localOnly && local != null && local.chapter.id != (saved?.chapterId ?: chapter.id)) {
                        val source = sourceDisplayName(local.chapter.sourceId)
                        ChapterMenuAction(Icons.Outlined.DownloadDone, "阅读已下载版本 · $source", available) {
                            act { recordReturnFocus(chapter); keyboard?.hide(); onReadDownloaded(local, false) }
                        }
                    }
                }
                if (chapter.variants.isNotEmpty()) ChapterMenuAction(Icons.Outlined.Public, "选择本章来源", available) {
                    act(showSources = true) {}
                }
                ChapterMenuAction(Icons.Outlined.Download, "选择来源下载", available) {
                    val anchor = selectedChapterAnchor
                    act { onDownload(chapter, anchor) }
                }
            }
        }
    }
}

@Composable
private fun ChapterMenuAction(
    icon: ImageVector, text: String, enabled: Boolean, primary: Boolean = false, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    TextButton(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled,
        shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        colors = ButtonDefaults.textButtonColors(
            containerColor = if (primary) colors.primaryContainer else Color.Transparent,
            contentColor = if (primary) colors.onPrimaryContainer else DetailForeground,
        )) {
        Icon(icon, null, Modifier.size(19.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** Directory failures can carry upstream text, so display only fixed app wording. */
private fun detailCatalogFailureLabel(error: String): String = when (error) {
    "此来源已移除，请重新导入该源。" -> "此来源已移除，可在来源设置中重新导入"
    "这个正文来源尚未安装或当前版本不兼容。" -> "此来源尚未安装或当前版本不兼容"
    "Komiic 要求登录后访问；当前公开来源没有附加账号。" -> "此来源要求登录后查看目录"
    "再漫画隐藏了本作品的章节目录，匿名访问不能确认完整目录。",
    "再漫画限制了本作品的匿名访问，请查看原站权限说明。" -> "此来源未向匿名访问开放完整目录"
    "包子要求站点验证或拒绝当前访问；当前来源没有自动验证能力。" -> "此来源要求站点验证或限制当前访问"
    "包子要求先完成站点验证，未把验证页当成空目录。" -> "此来源要求完成站点验证"
    "章节目录 超时，请检查网络后重试。" -> "等待章节目录超时"
    "章节目录 连接或数据读取失败，请检查网络后重试。" -> "未能连接来源或完整读取目录"
    "章节目录 来源暂时繁忙，请稍后重试。" -> "来源暂时繁忙"
    "来源章节目录为空或不完整，请稍后刷新。",
    "如漫画没有返回完整章节目录。" -> "来源未返回完整目录"
    "MangaDex 暂无可直接读取的中文或英语章节；外链、下架章节不计入可读目录。" -> "MangaDex 暂无可直接阅读的中文或英语章节"
    "如漫画未返回公开章节目录。", "如漫画暂未返回公开可读章节。", "MangaBZ 暂无公开可读目录。" ->
        "此来源暂未返回公开章节"
    else -> "未能读取此来源的章节目录"
}

/** Least-common slots let two semantic grids retain independent widths without nested scrolling. */
private fun detailCatalogGridUnits(chapters: Int, volumes: Int): Int {
    var a = chapters
    var b = volumes
    while (b != 0) {
        val remainder = a % b
        a = b
        b = remainder
    }
    return chapters / a * volumes
}

/** The selected group keeps its anchor while other groups reveal inside this control row. */
@Composable
private fun ChapterGroups(
    groups: Map<String, Int>,
    total: Int,
    selected: String?,
    active: Boolean,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val allChoices = remember(groups, total) {
        buildList<Pair<String?, Int>> {
            add(null to total)
            groups.forEach { (name, count) -> add(name to count) }
        }
    }
    var expanded by remember { mutableStateOf(false) }
    var closeAfterChoice by remember { mutableStateOf(false) }
    val presence = remember { MutableTransitionState(false) }
    presence.targetState = expanded && active
    val present = presence.currentState || presence.targetState || !presence.isIdle
    // A selected row must survive its own exit; excluding the new selection
    // during the fold otherwise reorders the strip underneath the user's tap.
    var choices by remember { mutableStateOf(allChoices.filter { it.first != selected }) }
    val motion = LocalMotionEnabled.current
    val scroll = rememberScrollState()
    val interaction = remember { MutableInteractionSource() }
    val selectedLabel = selected?.let(::chapterGroupLabel) ?: "全部"
    val turn by animateFloatAsState(if (expanded) 180f else 0f,
        if (motion) tween(MangaMotion.Content) else snap(), label = "chapter-group-disclosure")
    BackHandler(active && expanded) { closeAfterChoice = false; expanded = false }
    LaunchedEffect(active) { if (!active) { closeAfterChoice = false; expanded = false } }
    LaunchedEffect(present, allChoices, selected) {
        if (!present) {
            choices = allChoices.filter { it.first != selected }
            scroll.scrollTo(0)
        }
    }
    LaunchedEffect(closeAfterChoice, selected, motion) {
        if (closeAfterChoice) {
            if (motion) delay(MangaMotion.Quick.toLong())
            expanded = false
            closeAfterChoice = false
        }
    }
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically) {
        // Leave room for the scrollable choices alongside the download actions on narrow phones.
        val selector = if (present && platformKind == PlatformKind.ANDROID) Modifier.weight(1f, fill = false)
            else Modifier
        Row(selector.heightIn(min = 44.dp).widthIn(min = 44.dp, max = 176.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
                onClickLabel = if (expanded) "收起章节分组" else "展开章节分组",
                onClick = {
                    closeAfterChoice = false
                    if (!expanded && !present) choices = allChoices.filter { it.first != selected }
                    expanded = !expanded
                })
            .motionPress(interaction, enabled = active, pressedScale = .98f)
            .semantics {
                contentDescription = "章节分组，当前$selectedLabel"
                stateDescription = if (expanded) "已展开" else "已收起"
            }.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MotionTabContent(selected = selectedLabel,
                contentKey = { it }, order = { value ->
                    allChoices.indexOfFirst { (name, _) -> (name?.let(::chapterGroupLabel) ?: "全部") == value }
                }, fillContent = false, modifier = Modifier.weight(1f, fill = false)) { label ->
                Text(label, color = DetailSecondary, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(14.dp).graphicsLayer { rotationZ = turn },
                tint = DetailMuted)
        }
        AnimatedVisibility(presence,
            modifier = Modifier.weight(1f),
            enter = fadeIn(tween(if (motion) MangaMotion.Quick else 0)) +
                expandHorizontally(tween(if (motion) MangaMotion.Content else 0,
                    easing = MangaMotion.EnterEasing), expandFrom = Alignment.Start),
            exit = fadeOut(tween(if (motion) MangaMotion.Quick else 0)) +
                shrinkHorizontally(tween(if (motion) MangaMotion.Content else 0,
                    easing = MangaMotion.ExitEasing), shrinkTowards = Alignment.Start)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                choices.forEach { (name, count) ->
                    androidx.compose.runtime.key(name) {
                        val label = name?.let(::chapterGroupLabel) ?: "全部"
                        val rowInteraction = remember { MutableInteractionSource() }
                        val chosen = selected == name
                        val choiceBackground by animateColorAsState(
                            if (chosen) DetailForeground.copy(alpha = .075f) else Color.Transparent,
                            if (motion) tween(MangaMotion.Quick) else snap(), label = "chapter-choice-background")
                        val choiceColor by animateColorAsState(if (chosen) DetailForeground else DetailSecondary,
                            if (motion) tween(MangaMotion.Quick) else snap(), label = "chapter-choice-label")
                        Row(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                            .background(choiceBackground)
                            .selectable(selected = chosen, enabled = active && expanded, role = Role.Tab,
                                interactionSource = rowInteraction, indication = null, onClick = {
                                    onSelect(name)
                                    if (motion && !chosen) closeAfterChoice = true
                                    else { closeAfterChoice = false; expanded = false }
                                })
                            .motionPress(rowInteraction, enabled = active && expanded, pressedScale = .985f)
                            .semantics { contentDescription = "$label，$count 章" }
                            .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(label, color = choiceColor, fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(count.toString(), color = DetailMuted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

private val VolumeTitle = Regex(
    """^(?:第\s*)?[0-9０-９零〇一二三四五六七八九十百千两兩]+\s*[卷巻册冊](?=$|[\s（(:：·-])|^vol(?:ume)?\.?\s*[0-9]+(?=$|[\s（(:：·-])""",
    RegexOption.IGNORE_CASE,
)

private fun isVolumeChapter(chapter: Chapter): Boolean =
    isVolumeGroup(chapter.group) || VolumeTitle.containsMatchIn(chapter.title.trim())

private fun isVolumeGroup(name: String): Boolean = name.contains("单行本") || name.contains("單行本")

private fun isDefaultChapterGroup(name: String): Boolean =
    name.isBlank() || name == "默认" || name == "默認" || name.equals("default", ignoreCase = true)

internal fun chapterGroupLabel(name: String): String = if (isDefaultChapterGroup(name)) "章节" else name

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ChapterTile(
    chapter: Chapter,
    entry: DownloadEntry?,
    preparation: ChapterPreparationState?,
    alternateDownload: String?,
    progress: ReadingProgress?,
    current: Boolean,
    searchResult: Boolean,
    longTitles: Boolean,
    searchGroup: String?,
    progressKnown: Boolean,
    downloadMode: Boolean,
    height: Dp,
    enabled: Boolean,
    sourceEnabled: Boolean,
    modifier: Modifier = Modifier,
    onRead: () -> Unit,
    onDownload: () -> Unit,
    onActions: () -> Unit,
    onSources: (Rect?) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val desktop = platformKind == PlatformKind.DESKTOP
    val desktopActions = if (desktop && enabled) listOf(
        DesktopMenuAction("阅读章节", icon = Icons.Outlined.AutoStories, onClick = onRead),
        DesktopMenuAction("选择来源下载", icon = Icons.Outlined.Download, onClick = onDownload),
        DesktopMenuAction("选择章节来源", icon = Icons.Outlined.Tune, enabled = sourceEnabled && chapter.variants.isNotEmpty()) { onSources(null) },
        DesktopMenuAction("章节信息", icon = Icons.Outlined.Info, onClick = onActions),
    ) else emptyList()
    val complete = detailReadingFraction(progress) == 1f
    val readingColor = MaterialTheme.colorScheme.primary
    val hasDownloadMark = downloadMode || entry != null || preparation != null
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val markSize = 10.dp * fontScale
    if (desktop || searchResult) {
        val hovered by interaction.collectIsHoveredAsState()
        val focused = motionFocusVisible(interaction.collectIsFocusedAsState().value)
        val colors = MaterialTheme.colorScheme
        val fill = animateColorAsState(when {
            current -> readingColor.copy(alpha = if (hovered || focused) .14f else .085f)
            hovered || focused -> colors.onSurface.copy(alpha = .065f)
            else -> Color.Transparent
        }, if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(), label = "chapter-row")
        val reading = when {
            current && complete -> "续读章节 · 已读完"
            current -> progress?.let(::detailReadingPage)?.let { "上次读至第 $it 页" } ?: "续读章节"
            complete -> "已读完"
            progress != null -> detailReadingPercent(progress)?.let { "读至 $it%" } ?: "阅读中"
            else -> null
        }
        DesktopContextMenuArea(desktopActions) {
            Row(modifier.fillMaxWidth().padding(vertical = 2.dp).heightIn(min = height)
                .clip(RoundedCornerShape(9.dp)).drawBehind {
                    drawRect(fill.value)
                    if (current) {
                        val w = 3.dp.toPx()
                        val h = minOf(25.dp.toPx(), size.height)
                        val x = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - w
                        drawRoundRect(readingColor, Offset(x, (size.height - h) / 2f), Size(w, h), CornerRadius(w / 2f))
                    }
                }
                .combinedClickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button,
                    onClickLabel = if (downloadMode) "选择来源下载章节" else "阅读章节",
                    onLongClickLabel = if (desktop) null else "章节详情和操作",
                    onLongClick = if (desktop) null else onActions,
                    onClick = if (downloadMode) onDownload else onRead)
                .motionPress(interaction, enabled, pressedScale = .99f).semantics {
                    contentDescription = chapter.title
                    stateDescription = listOf(if (current) "续读章节" else "",
                        chapterReadingStatus(progress, progressKnown), chapterStatus(entry, null, preparation, alternateDownload))
                        .filter(String::isNotBlank).joinToString("，")
                }.padding(start = 12.dp, end = 3.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(mangaNumberText(chapter.title), color = when {
                        current -> readingColor
                        complete -> DetailSecondary
                        else -> DetailForeground
                    }, style = MaterialTheme.typography.titleSmall.copy(fontWeight = if (current) FontWeight.SemiBold
                        else FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        if (searchGroup != null) Text(searchGroup, Modifier.align(Alignment.CenterVertically),
                            color = DetailMuted, style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (reading != null) Row(Modifier.align(Alignment.CenterVertically),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            ChapterReadMark(progress, progressKnown, size = 11.dp)
                            Text(reading, color = DetailSecondary, style = mangaMetricValueStyle(11.sp, 15.sp))
                        }
                        CatalogSourceEntry(chapter, Modifier.align(Alignment.CenterVertically), enabled = sourceEnabled,
                            onOpen = { anchor -> if (downloadMode) onDownload() else onSources(anchor) })
                        if (hasDownloadMark) Row(Modifier.align(Alignment.CenterVertically),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            ChapterDownloadMark(entry, downloadMode, size = 12.dp, preparation = preparation,
                                alternateDownload = alternateDownload)
                            val failed = preparation?.phase == ChapterPreparationPhase.FAILED ||
                                (preparation == null && entry?.status == DownloadStatus.FAILED)
                            val label = alternateDownload ?: if (failed && !downloadMode) "下载未完成"
                                else chapterDownloadLabel(entry, preparation)
                            if (label.isNotBlank()) Text(mangaNumberText(label),
                                color = if (failed) colors.error else DetailSecondary,
                                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (desktop) Box(Modifier.size(32.dp)) { DesktopMoreButton(desktopActions, label = chapter.title + "的操作") }
            }
        }
        return
    }
    Box(modifier.fillMaxWidth().height(height.coerceAtLeast(48.dp))) {
        DesktopContextMenuArea(desktopActions) {
            Box(
                Modifier.fillMaxSize()
                    .combinedClickable(
                        enabled = enabled, interactionSource = interaction, indication = null,
                        role = Role.Button,
                        onClickLabel = if (downloadMode) "选择来源下载章节" else "阅读章节",
                        onLongClickLabel = "章节详情和操作",
                        onClick = if (downloadMode) onDownload else onRead,
                        onLongClick = if (desktop) null else onActions,
                    )
                    .semantics {
                        contentDescription = chapter.title
                        stateDescription = listOf(if (current) "续读章节" else "",
                            chapterReadingStatus(progress, progressKnown), chapterStatus(entry, null, preparation, alternateDownload))
                            .filter(String::isNotBlank).joinToString("，")
                    },
            ) {
                Column(Modifier.fillMaxSize().padding(vertical = 4.dp)
                    .motionPress(interaction, enabled, pressedScale = .98f)
                    .clip(RoundedCornerShape(10.dp))
                    .then(if (current) Modifier.background(readingColor.copy(alpha = .09f)).drawBehind {
                        val width = 2.dp.toPx()
                        val height = minOf(size.height, 14.dp.toPx())
                        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                        drawRoundRect(readingColor, Offset(x, (size.height - height) / 2f),
                            Size(width, height), CornerRadius(width / 2f))
                    } else Modifier)
                    .padding(horizontal = 7.dp)) {
                    Box(Modifier.fillMaxWidth().height((if (longTitles) 40.dp else 20.dp) * fontScale),
                        contentAlignment = Alignment.CenterStart) {
                        Text(
                            mangaNumberText(chapter.title), color = when {
                                current -> readingColor
                                complete -> DetailSecondary
                                else -> DetailForeground
                            },
                            fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (longTitles) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(Modifier.fillMaxWidth().height(20.dp * fontScale), verticalAlignment = Alignment.CenterVertically) {
                        CatalogSourceEntry(chapter,
                            enabled = sourceEnabled,
                            onOpen = { anchor -> if (downloadMode) onDownload() else onSources(anchor) })
                        val label = if (!longTitles) null else when {
                            complete -> "已读完"
                            current -> progress?.let(::detailReadingPage)?.let { "第 $it 页" } ?: "续读"
                            progress != null -> detailReadingPercent(progress)?.let { "$it%" }
                            else -> null
                        }
                        if (label == null) Spacer(Modifier.weight(1f))
                        else Text(mangaNumberText(label), modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                            style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (current) readingColor else DetailSecondary)
                        Row(Modifier.width(markSize * 2f + 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(markSize), contentAlignment = Alignment.Center) {
                                if (progress != null) ChapterReadMark(progress, progressKnown, size = markSize)
                            }
                            Box(Modifier.size(markSize), contentAlignment = Alignment.Center) {
                                if (hasDownloadMark) ChapterDownloadMark(entry, downloadMode, size = markSize,
                                    preparation = preparation, alternateDownload = alternateDownload)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One quiet source entry replaces repeated competing marks inside every chapter. */
@Composable
private fun CatalogSourceEntry(chapter: Chapter, modifier: Modifier = Modifier,
    enabled: Boolean = true, onOpen: (Rect?) -> Unit) {
    if (chapter.variants.isEmpty()) {
        Box(modifier.height(20.dp), contentAlignment = Alignment.CenterStart) {
            ChapterSourceLogo(chapter.sourceId, sourceDisplayName(chapter.sourceId),
                Modifier.size(13.dp), muted = true)
        }
        return
    }
    val anchor = remember(chapter.logicalId, chapter.id) { PopupAnchor() }
    if (platformKind == PlatformKind.DESKTOP) {
        val interaction = remember(chapter.id) { MutableInteractionSource() }
        val source = remember(chapter.id, chapter.sourceId, chapter.variants) {
            chapter.variants.firstOrNull { it.storageId == chapter.id }
                ?: chapter.variants.firstOrNull { it.sourceId == chapter.sourceId } ?: chapter.variants.first()
        }
        val label = remember(chapter.variants) {
            val sources = chapter.variants.distinctBy { it.sourceId }.size
            when {
                sources > 1 -> "$sources 个来源"
                chapter.variants.size > 1 -> "${chapter.variants.size} 个版本"
                else -> "来源"
            }
        }
        Row(modifier.heightIn(min = 22.dp).clip(RoundedCornerShape(5.dp))
            .clickable(enabled = enabled, interactionSource = interaction, indication = null,
                role = Role.Button, onClickLabel = "选择本章来源", onClick = { onOpen(anchor.bounds()) })
            .motionPress(interaction, enabled = enabled, pressedScale = .97f)
            .semantics(mergeDescendants = true) { contentDescription = source.sourceName + "，" + label },
            horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            ChapterSourceLogo(source.sourceId, source.sourceName, Modifier.size(13.dp).then(anchor.modifier), muted = true)
            Text(label, color = DetailSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(11.dp), tint = DetailMuted)
        }
        return
    }
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        ReaderSourceStack(chapter, compact = true, enabled = enabled,
            modifier = anchor.modifier, onOpen = { onOpen(anchor.bounds()) })
    }

}

/** Share encoded variant IDs between the visible row's reading, preparation and transfer states. */
private class ChapterKeys(private val chapter: Chapter) {
    private val primary = chapter.id
    private val variants = if (chapter.variants.isEmpty()) emptyList() else chapter.variants.map { it.storageId }

    fun contains(record: ReadingProgress?): Boolean =
        record != null && (record.chapterId == primary || record.chapterId in variants)

    fun progress(positions: Map<String, ReadingProgress>?, latest: ReadingProgress?): ReadingProgress? {
        // The latest source may have a different page count from a previously finished edition.
        if (contains(latest)) return latest
        if (positions.isNullOrEmpty()) return null
        var recent: ReadingProgress? = null
        for (id in variants) {
            val record = positions[id] ?: continue
            if (detailReadingFraction(record) == 1f) return record
            if (recent == null || record.updatedAt > recent.updatedAt) recent = record
        }
        return positions[primary] ?: recent
    }

    fun localProgress(entry: DownloadEntry, positions: Map<String, ReadingProgress>?, latest: ReadingProgress?): ReadingProgress? =
        latest?.takeIf { it.chapterId == entry.chapter.id } ?: positions?.get(entry.chapter.id)

    fun completed(entries: Map<String, DownloadEntry>): DownloadEntry? {
        fun ready(id: String) = entries[id]?.takeIf { it.status == DownloadStatus.COMPLETED }
        return ready(primary) ?: variants.firstNotNullOfOrNull(::ready)
    }

    fun download(entries: Map<String, DownloadEntry>): DownloadEntry? {
        entries[primary]?.let { return it }
        var first: DownloadEntry? = null
        for (id in variants) {
            val entry = entries[id] ?: continue
            if (entry.status == DownloadStatus.COMPLETED) return entry
            if (first == null) first = entry
        }
        return first
    }

    /** The ordinary catalogue still opens the default variant when it borrows this badge. */
    fun alternateDownloadLabel(entries: Map<String, DownloadEntry>, preparations: Map<String, ChapterPreparationState>,
        entry: DownloadEntry?, downloadMode: Boolean): String? {
        if (platformKind != PlatformKind.ANDROID || downloadMode || entry == null ||
            entry.status != DownloadStatus.COMPLETED || entry.chapter.id == primary ||
            primary in entries || primary in preparations) return null
        val defaultSource = chapter.variants.firstOrNull { it.storageId == primary }?.sourceId
            ?.takeIf { it.isNotBlank() } ?: return null
        return "其他来源已下载".takeIf {
            chapter.variants.any { it.storageId == entry.chapter.id && it.sourceId.isNotBlank() && it.sourceId != defaultSource }
        }
    }

    fun preparation(records: Map<String, ChapterPreparationState>, entry: DownloadEntry?): ChapterPreparationState? {
        if (records.isEmpty()) return null
        // An active transfer owns its own progress. Only a retry of the same version may replace
        // a paused or failed transfer's mark while its new manifest is being prepared.
        return when (entry?.status) {
            null -> records[primary] ?: variants.firstNotNullOfOrNull { records[it] }
            DownloadStatus.FAILED, DownloadStatus.PAUSED -> records[entry.chapter.id]
            else -> null
        }
    }
}

@Composable
internal fun ChapterDownloadMark(entry: DownloadEntry?, showDownload: Boolean, size: Dp = 14.dp,
    preparation: ChapterPreparationState? = null, alternateDownload: String? = null) {
    if (preparation != null) {
        val failed = preparation.phase == ChapterPreparationPhase.FAILED
        Icon(if (failed) Icons.Outlined.Refresh else Icons.Outlined.Schedule, chapterDownloadLabel(entry, preparation),
            modifier = Modifier.size(size), tint = if (failed) MaterialTheme.colorScheme.error else DetailMuted)
        return
    }
    if (entry == null && !showDownload) {
        Spacer(Modifier.size(size))
        return
    }
    val fraction = entry?.takeIf { it.totalPages > 0 }?.let {
        (it.completedPages.toFloat() / it.totalPages).coerceIn(0f, 1f)
    }
    val downloadProgress by animateFloatAsState(fraction ?: 0f,
        animationSpec = if (LocalMotionEnabled.current) tween(MangaMotion.Content) else snap(),
        label = "chapter-download-mark")
    MotionSwap(Triple(entry?.status, showDownload, alternateDownload), Modifier.size(size)) { (status, showDownload, alternate) ->
        when (status) {
            DownloadStatus.RUNNING -> if (fraction == null) {
                MotionBusyIndicator(Modifier.size(size).semantics { contentDescription = "正在下载" },
                    color = DetailSecondary, strokeWidth = 1.5.dp)
            } else Box(Modifier.size(size)) {
                Icon(Icons.Outlined.Download, "正在下载", tint = DetailMuted.copy(alpha = .3f), modifier = Modifier.size(size))
                Icon(Icons.Outlined.Download, null, tint = DetailForeground,
                    modifier = Modifier.size(size).drawWithContent {
                        clipRect(top = this.size.height * (1f - downloadProgress)) { this@drawWithContent.drawContent() }
                    })
            }
            DownloadStatus.QUEUED -> Icon(Icons.Outlined.Schedule, "等待下载",
                tint = DetailMuted, modifier = Modifier.size(size))
            DownloadStatus.COMPLETED -> Icon(
                if (alternate == null) Icons.Outlined.DownloadDone else Icons.Outlined.DownloadForOffline,
                alternate ?: "已下载", tint = DetailForeground, modifier = Modifier.size(size))
            DownloadStatus.PAUSED -> Icon(Icons.Outlined.Pause, "下载暂停", tint = DetailMuted, modifier = Modifier.size(size))
            DownloadStatus.WAITING -> Icon(Icons.Outlined.Schedule, "等待恢复下载", tint = DetailMuted, modifier = Modifier.size(size))
            DownloadStatus.FAILED -> Icon(Icons.Outlined.Refresh, "下载失败",
                tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(size))
            else -> if (showDownload) Icon(Icons.Outlined.Download, "下载",
                tint = DetailMuted, modifier = Modifier.size(size))
        }
    }
}

internal fun chapterStatus(entry: DownloadEntry?, progress: ReadingProgress?,
    preparation: ChapterPreparationState? = null, alternateDownload: String? = null): String = listOfNotNull(
    progress?.let { chapterReadingStatus(it) },
    if (preparation != null) chapterDownloadLabel(entry, preparation) else when (entry?.status) {
        DownloadStatus.RUNNING -> if (entry.totalPages > 0) "正在下载 ${entry.completedPages}/${entry.totalPages}" else "正在下载"
        DownloadStatus.QUEUED -> "等待下载"
        DownloadStatus.WAITING -> "等待恢复下载"
        DownloadStatus.PAUSED -> "下载已暂停"
        DownloadStatus.FAILED -> "下载未完成，可重试"
        DownloadStatus.COMPLETED -> alternateDownload ?: "已下载"
        else -> null
    },
).joinToString("，")
