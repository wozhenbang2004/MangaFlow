package dev.mangaflow.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.Manga
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.storage.LibraryStore
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.CatalogReading
import dev.mangaflow.ui.ChapterOrderControl
import dev.mangaflow.ui.ChapterReadingTabs
import dev.mangaflow.ui.chapterReadingOptions
import dev.mangaflow.ui.rememberChapterBuckets
import dev.mangaflow.ui.searchKeyboardVisible
import dev.mangaflow.ui.ChapterDownloadMark
import dev.mangaflow.ui.ChapterReadMark
import dev.mangaflow.ui.ChapterSearchField
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.DownloadRunIdentity
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.chapterDownloadLabel
import dev.mangaflow.ui.chapterGroupLabel
import dev.mangaflow.ui.chapterTitlesNeedRoom
import dev.mangaflow.ui.detailReadingFraction
import dev.mangaflow.ui.detailReadingPage
import dev.mangaflow.ui.detailReadingPercent
import dev.mangaflow.ui.mangaNumberText
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionBusyIndicator as CircularProgressIndicator
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTextButton as TextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.rememberChapterPositions
import dev.mangaflow.ui.rememberMatchingChapters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private fun DownloadEntry.readerCatalogDownload(): String {
    val phase = when (status) {
        DownloadStatus.PAUSED -> "下载暂停"
        DownloadStatus.WAITING -> "等待恢复"
        DownloadStatus.FAILED -> "下载失败"
        else -> return chapterDownloadLabel(this, null)
    }
    return if (completedPages > 0 && totalPages > 0) "$phase · 已存 $completedPages/$totalPages 页" else phase
}

private fun nativeMemberOrder(rows: List<Chapter>): List<Chapter> =
    if ((1 until rows.size).any { rows[it - 1].index > rows[it].index }) rows.sortedBy(Chapter::index) else rows

private class ReaderDirectoryDownloads(entries: List<DownloadEntry>) {
    val byChapter = entries.associateBy { it.chapter.id }
    val completed = buildSet<String> {
        for ((id, entry) in byChapter) if (entry.status == DownloadStatus.COMPLETED) add(id)
    }
}

/** Keep changes to the current or downloading chapter local to the affected row. */
@Composable
private fun ReaderChapterCell(
    chapter: Chapter, selected: Boolean, active: Boolean, list: Boolean, expanded: Boolean,
    groupLabel: String?, progress: ReadingProgress?, historyKnown: Boolean, download: DownloadEntry?,
    highlight: Modifier, onSelect: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val interaction = remember(chapter.id) { MutableInteractionSource() }
    val hovered = desktop && interaction.collectIsHoveredAsState().value
    val reading = when {
        selected -> "正在读"
        !list && !expanded -> null
        detailReadingFraction(progress) == 1f -> "已读完"
        progress != null && list -> detailReadingPage(progress)?.let { "读至 $it/${progress.pageCount} 页" }
        else -> detailReadingPercent(progress)?.let { "$it%" }
    }
    val metadata = remember(groupLabel, reading, download, list) {
        val saved = if (list) download?.readerCatalogDownload() else null
        listOfNotNull(groupLabel, reading, saved).joinToString(" · ")
    }
    val fill = when {
        selected -> colors.primary.copy(alpha = if (hovered) .18f else .13f)
        hovered -> colors.onSurface.copy(alpha = .075f)
        list -> Color.Transparent
        else -> colors.onSurface.copy(alpha = .042f)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = if (list && !desktop) 56.dp else 48.dp)
        .clip(RoundedCornerShape(12.dp)).background(fill).then(highlight)
        .selectable(selected = selected, enabled = active, role = Role.RadioButton,
            interactionSource = interaction, indication = null, onClick = { onSelect(chapter.id) })
        .motionPress(interaction, enabled = active, pressedScale = .985f)
        .padding(start = if (list) 5.dp else 3.dp, end = if (list) 12.dp else 6.dp,
            top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(if (list) 12.dp else 6.dp), contentAlignment = Alignment.CenterStart) {
            if (selected) Spacer(Modifier.size(3.dp, 19.dp).background(colors.primary, CircleShape))
        }
        Column(Modifier.weight(1f)) {
            Text(mangaNumberText(chapter.title), color = if (selected) colors.primary else colors.onSurface,
                fontSize = if (list) 15.sp else 13.sp, lineHeight = if (list) 21.sp else 18.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = if (list) 3 else 2, overflow = TextOverflow.Ellipsis)
            if ((list || expanded) && metadata.isNotEmpty()) Text(mangaNumberText(metadata),
                color = colors.onSurfaceVariant, fontSize = 11.sp, lineHeight = 16.sp,
                maxLines = if (list) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ChapterReadMark(progress, known = historyKnown)
            if (download != null) ChapterDownloadMark(download, showDownload = false, size = 13.dp)
        }
        if (list && !desktop) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
            Modifier.padding(start = 8.dp).size(18.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
internal fun ReaderChaptersDialog(
    visible: Boolean,
    details: Boolean,
    onDetails: (Boolean) -> Unit,
    backdrop: HazeState,
    manga: Manga,
    library: LibraryStore,
    chapters: List<Chapter>,
    currentId: String,
    downloadStore: DownloadStore,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onSelect: (String) -> Unit,
    embedded: Boolean = false,
    query: String,
    onQuery: (String) -> Unit,
    focusRequest: Int,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val android = platformKind == PlatformKind.ANDROID
    var reversed by key(manga.id, "order") { rememberSaveable { mutableStateOf(false) } }
    val groupPositions = key(manga.id, if (embedded) null else currentId) { rememberSaveableStateHolder() }
    val positions = rememberChapterPositions(manga, library, active = visible)
    val catalogBusy = rememberDelayedBusy(visible && loading)
    var searchExpanded by rememberSaveable(manga.id) { mutableStateOf(false) }
    var mobileFindRequest by rememberSaveable(manga.id) { mutableIntStateOf(0) }
    val searchVisible = desktop || android && searchExpanded
    val search = query.trim().takeIf { searchVisible }.orEmpty()
    val searching = search.isNotEmpty()
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val panel: @Composable () -> Unit = {
        // Project only while the catalog is mounted. A group switch reuses membership
        // and only orders the groups that are actually displayed.
        val grouped = remember(chapters) { chapters.groupBy(Chapter::group) }
        val groups = remember(chapters) { grouped.keys.toList() }
        val groupLabels = remember(groups) { groups.map(::chapterGroupLabel) }
        val currentGroup = remember(chapters, currentId) { chapters.firstOrNull { it.id == currentId }?.group }
        val results = rememberMatchingChapters(chapters, search)
        val compactField = android && searchExpanded && LocalMangaWindow.current.panelHeight < 440.dp * fontScale
        val inputShort = compactField && searchKeyboardVisible()
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val stackHeading = android && (LocalMangaWindow.current.width < 390.dp || fontScale > 1.2f)
        val headingActionSize = if (embedded) 36.dp else if (desktop) 40.dp else 48.dp
        var selectedGroup by rememberSaveable(manga.id, currentId) { mutableStateOf<String?>(null) }
        var locateCurrent by remember(manga.id, currentId, currentGroup, visible) { mutableStateOf<Any?>(null) }
        val group = selectedGroup?.takeIf { it in groups } ?: currentGroup ?: groups.firstOrNull().orEmpty()
        var filter by remember(manga.id, visible, group) { mutableStateOf(CatalogReading.ALL) }
        val filtered = filter != CatalogReading.ALL
        val downloadFlow = remember(downloadStore, manga.id) {
            // This read-only list displays chapter state and saved pages. Byte ticks and
            // speed samples still reach the download tools without rebuilding this grid.
            downloadStore.observeManga(manga.id).distinctUntilChanged { before, after ->
                before.size == after.size && before.indices.all { index ->
                    val old = before[index]
                    val new = after[index]
                    old === new || old.chapter.id == new.chapter.id && old.status == new.status &&
                        old.createdAt == new.createdAt && old.progress.generation == new.progress.generation &&
                        old.completedPages == new.completedPages && old.totalPages == new.totalPages
                }
            }.map { ReaderDirectoryDownloads(it) }.flowOn(Dispatchers.Default)
        }
        val initialDownloads = remember(downloadStore, manga.id) {
            ReaderDirectoryDownloads(downloadStore.mangaEntries(manga.id))
        }
        val downloads by downloadFlow.collectAsStateWithLifecycle(initialValue = initialDownloads)
        val saved = downloads.byChapter
        val completedIds = downloads.completed
        // Blank queries stay within the selected group. All three layouts share one
        // identity projection, while explicit searches always span the whole book.
        val members = remember(grouped, group) { nativeMemberOrder(grouped[group].orEmpty()) }
        val scope = if (searching) results else members
        val options = chapterReadingOptions(positions != null && (positions.isNotEmpty() || completedIds.isNotEmpty()),
            completedIds.isNotEmpty(), filter)
        val buckets = if (options.size > 1) rememberChapterBuckets(scope, positions, null, completedIds,
            mergeEditions = false) else null
        fun rowsFor(option: CatalogReading): List<Chapter>? = when {
            option == CatalogReading.ALL || scope.isNullOrEmpty() -> scope
            option != CatalogReading.DOWNLOADED && positions == null -> null
            else -> buckets?.readingRows(option)
        }
        val missingHistory = filtered && filter != CatalogReading.DOWNLOADED && positions == null
        val matched = rowsFor(filter)
        val shown = remember(matched, reversed) { if (reversed) matched?.asReversed() else matched }
        val openMatch = if (searching && visible && !loading && error == null) shown?.singleOrNull() else null
        val latestRows by rememberUpdatedState(shown)
        fun choose(id: String) {
            if (!visible || latestRows?.singleOrNull { it.id == id } == null) return
            if (filter.localOnly) {
                val savedRun = saved[id]?.let(::DownloadRunIdentity) ?: return
                if (downloadStore.mangaEntries(manga.id).none {
                    it.status == DownloadStatus.COMPLETED && savedRun.matches(it)
                }) return
            }
            keyboard?.hide()
            onSelect(id)
        }
        fun closeSearch() {
            keyboard?.hide()
            focus.clearFocus(force = true)
            onQuery("")
            searchExpanded = false
        }
        fun clearFilter() {
            filter = CatalogReading.ALL
            locateCurrent = null
        }
        val surface = if (embedded) Modifier.fillMaxSize().motionInputGate(visible)
            else Modifier.padding(horizontal = 16.dp).widthIn(max = 600.dp).fillMaxWidth()
        ReaderDialogSurface(surface, backdrop, dialogWindow = !embedded) {
            Column((if (embedded) Modifier.fillMaxSize() else Modifier.heightIn(max = LocalMangaWindow.current.panelHeight))
                .padding(horizontal = if (embedded) 14.dp else 16.dp, vertical = if (embedded) 2.dp else 10.dp)) {
                if (!compactField) Row(verticalAlignment = Alignment.CenterVertically) {
                    val countLabel = when {
                        chapters.isEmpty() && loading -> "正在读取"
                        chapters.isEmpty() && error != null -> "读取失败"
                        missingHistory -> "阅读记录暂不可用"
                        matched == null -> if (filtered && !searching) "正在筛选" else "正在查找"
                        searching && loading && matched.isEmpty() -> "正在补全目录"
                        android && searching -> "找到 ${matched.size} 章"
                        else -> "${matched.size} 章"
                    }
                    if (embedded) Text(mangaNumberText(countLabel), Modifier.weight(1f).padding(start = 2.dp),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else if (stackHeading) Column(Modifier.weight(1f).padding(end = 4.dp)) {
                        Text("章节", style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        Text(countLabel, color = colors.onSurfaceVariant, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Text("章节", Modifier.semantics { heading() },
                            style = if (desktop) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) FontWeight.SemiBold else null)
                        Text(mangaNumberText(countLabel), Modifier.weight(1f).padding(start = 8.dp),
                            color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if ((!desktop && !android) || catalogBusy) Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                        if (catalogBusy) CircularProgressIndicator(Modifier.size(13.dp)
                            .semantics { contentDescription = "正在补全章节目录" }, color = colors.onSurfaceVariant, strokeWidth = 1.5.dp)
                    }
                    if (android && (chapters.isNotEmpty() || searchExpanded)) {
                        val searchLabel = if (searchExpanded) "收起章节搜索" else "查找章节"
                        ReaderIcon(if (searchExpanded) Icons.Rounded.ExpandLess else Icons.Outlined.Search,
                            searchLabel, interactive = visible) {
                            if (searchExpanded) closeSearch() else {
                                searchExpanded = true
                                mobileFindRequest++
                            }
                        }
                    }
                    ReaderIcon(Icons.Outlined.MyLocation, "定位当前话", enabled = currentGroup != null,
                        interactive = visible, buttonSize = headingActionSize) {
                        if (android && searchExpanded) closeSearch() else onQuery("")
                        clearFilter()
                        selectedGroup = null
                        locateCurrent = Any()
                    }
                    ReaderIcon(Icons.Rounded.Refresh, "刷新目录", enabled = !loading, interactive = visible,
                        buttonSize = headingActionSize, onClick = onRetry)
                    if (!embedded) ReaderIcon(Icons.Rounded.Close, "关闭目录", buttonSize = headingActionSize, onClick = onDismiss)
                }
                if (searchVisible) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ChapterSearchField(
                        query, { locateCurrent = null; onQuery(it) }, if (android) mobileFindRequest else focusRequest, visible,
                        Modifier.weight(1f).padding(vertical = if (compactField) 0.dp else 4.dp),
                        onOpenMatch = openMatch?.let { match -> { choose(match.id) } },
                        openMatchKey = openMatch?.let { match ->
                            if (filter.localOnly) saved[match.id]?.let(::DownloadRunIdentity) else match
                        },
                        showKeyboardOnOpen = android, submitSingleMatch = true, acceptNumpadEnter = desktop,
                    )
                    if (compactField) ReaderIcon(Icons.Rounded.ExpandLess, "收起章节搜索", interactive = visible, onClick = ::closeSearch)
                }
                if (groups.size > 1 && !searching && !inputShort) MotionTabs(
                    selected = groups.indexOf(group), labels = groupLabels, enabled = visible, onSelect = {
                        locateCurrent = null
                        selectedGroup = groups[it]
                    },
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    compact = true, controlHeight = 48.dp, underline = true,
                    indicator = colors.onSurface.copy(alpha = .75f), fontSize = 12.sp,
                )
                if (!inputShort && (chapters.size > 1 || filtered)) Row(Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (options.size > 1) {
                        ChapterReadingTabs(options, filter, visible, sizeOf = { rowsFor(it)?.size },
                            modifier = Modifier.weight(1f)) { next ->
                            locateCurrent = null
                            filter = next
                        }
                    } else Spacer(Modifier.weight(1f))
                    if (chapters.size > 1) {
                        ChapterOrderControl(reversed, visible, compact = options.size > 1) {
                            reversed = !reversed
                            locateCurrent = null
                        }
                        if (!searching) ReaderIcon(if (details) Icons.Outlined.GridView else Icons.Outlined.ViewList,
                            if (details) "切换为紧凑网格" else "列表显示阅读和下载进度", interactive = visible,
                            buttonSize = if (android) 48.dp else 44.dp) {
                            locateCurrent = null
                            onDetails(!details)
                        }
                    }
                }
                if (!loading && !inputShort && error != null) Text(error, Modifier.padding(vertical = 6.dp),
                    color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                MotionTabContent(
                    selected = group,
                    modifier = (if (embedded) Modifier.weight(1f).fillMaxWidth()
                        else Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 450.dp)),
                    contentKey = { it }, order = { groups.indexOf(it) },
                    fillContent = embedded,
                ) { targetGroup -> groupPositions.SaveableStateProvider((if (reversed) "desc:" else "asc:") + targetGroup) {
                    val active = visible && targetGroup == group
                    val groupChapters = remember(grouped, targetGroup, reversed) {
                        val native = if (targetGroup == group) members else nativeMemberOrder(grouped[targetGroup].orEmpty())
                        if (reversed) native.asReversed() else native
                    }
                    val targetChapters = if (targetGroup == group || searching) shown else groupChapters
                    // Both layouts share one keyed grid, so changing the density
                    // keeps the visible chapter instead of returning to the current one.
                    val listResults = searching || details
                    val longTitles = !listResults && remember(groupChapters) {
                        chapterTitlesNeedRoom(groupChapters.asSequence())
                    }
                    val precedingItems = if (listResults || longTitles) 2 else 6
                    val initialIndex = remember(groupChapters, currentId) { groupChapters.indexOfFirst { it.id == currentId } }
                    val catalogPosition = rememberLazyGridState(
                        initialFirstVisibleItemIndex = (initialIndex - precedingItems).coerceAtLeast(0))
                    val state = when {
                        searching -> key(reversed, filter, search) { rememberLazyGridState() }
                        filtered -> key(reversed, filter) { rememberLazyGridState() }
                        else -> catalogPosition
                    }
                    var positioned by rememberSaveable { mutableStateOf(initialIndex >= 0) }
                    val currentIndex by rememberUpdatedState(initialIndex)
                    val motion = LocalMotionEnabled.current
                    val request = locateCurrent
                    val highlight = remember(request, active, searching) { Animatable(0f) }
                    LaunchedEffect(active, request, searching, filtered, state, motion) {
                        if (!active) {
                            state.stopScroll()
                        } else if (filtered) {
                            // The full-directory anchor belongs only to catalogPosition.
                            return@LaunchedEffect
                        } else if (!searching && request != null && currentIndex >= 0) {
                            positioned = true
                            val layout = state.layoutInfo
                            val row = layout.visibleItemsInfo.firstOrNull { it.key == currentId && it.index == currentIndex }
                            if (state.isScrollInProgress || row == null || row.offset.y < layout.viewportStartOffset ||
                                row.offset.y + row.size.height > layout.viewportEndOffset) {
                                state.requestScrollToItem(currentIndex)
                            }
                            highlight.snapTo(1f)
                            if (motion) highlight.animateTo(0f, tween(640, easing = MangaMotion.ExitEasing))
                            else delay(420)
                            if (locateCurrent === request) locateCurrent = null
                        } else if (!searching && !positioned) {
                            // Locate a chapter that arrives late only while the reader is still at the top.
                            // After this first placement the keyed grid owns its scroll anchor.
                            val (moved, index) = snapshotFlow {
                                val moved = state.isScrollInProgress || state.firstVisibleItemIndex != 0 ||
                                    state.firstVisibleItemScrollOffset != 0
                                moved to currentIndex
                            }.first { (moved, index) -> moved || index >= 0 }
                            positioned = true
                            if (moved) {
                                if (selectedGroup == null) selectedGroup = targetGroup
                            } else state.requestScrollToItem((index - precedingItems).coerceAtLeast(0))
                        }
                    }
                    // Keep the input still and the previous scroll state detached while matching.
                    Box(if (searching) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
                    if (targetChapters == null) {
                        if (missingHistory) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("暂时无法筛选「${filter.label}」的章节", Modifier.weight(1f).padding(vertical = 12.dp),
                                color = colors.onSurfaceVariant, fontSize = 13.sp)
                            TextButton(onClick = ::clearFilter, enabled = active) { Text("清除筛选") }
                        }
                        return@Box
                    }
                    LazyVerticalGrid(
                        columns = if (listResults) GridCells.Fixed(1) else
                            GridCells.Adaptive((if (longTitles) 126.dp else 72.dp) * fontScale), state = state,
                        modifier = Modifier.fillMaxWidth().padding(end = if (desktop) 10.dp else 0.dp),
                        userScrollEnabled = active,
                        contentPadding = PaddingValues(top = 10.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(if (desktop && listResults) 2.dp else 6.dp),
                    ) {
                        if (targetChapters.isEmpty() && !loading && (error == null || chapters.isNotEmpty())) item(span = {
                            androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                        }) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                val empty = when {
                                    filtered -> "没有「${filter.label}」的章节"
                                    searching -> "没有符合条件的章节"
                                    else -> "暂无章节"
                                }
                                Text(empty, color = colors.onSurfaceVariant, fontSize = 13.sp,
                                    modifier = Modifier.weight(1f).padding(vertical = 12.dp))
                                if (filtered) TextButton(onClick = ::clearFilter, enabled = active) { Text("清除筛选") }
                                else if (searching) TextButton(onClick = { onQuery("") }, enabled = active) { Text("清除搜索") }
                            }
                        }
                        items(targetChapters, key = Chapter::id, span = if (listResults) {
                            { _ -> androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
                        } else null) { chapter ->
                            val selected = chapter.id == currentId
                            ReaderChapterCell(
                                chapter = chapter, selected = selected, active = active,
                                list = listResults, expanded = longTitles,
                                groupLabel = if (searching && groups.size > 1) chapterGroupLabel(chapter.group) else null,
                                progress = positions?.get(chapter.id), historyKnown = positions != null,
                                download = saved[chapter.id],
                                highlight = if (selected && request != null && active && !searching) Modifier.drawBehind {
                                    drawRect(colors.primary.copy(alpha = .16f * highlight.value))
                                } else Modifier,
                                onSelect = ::choose,
                            )
                        }
                    }
                    DesktopVerticalScrollbar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp))
                    }
                } }
            }
        }
    }
    if (embedded) panel()
    else MotionDialog(visible = visible, onDismissRequest = {
        if (android && searchExpanded) {
            onQuery("")
            searchExpanded = false
        } else if (desktop && query.isNotEmpty()) onQuery("")
        else onDismiss()
    },
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onClosed = if (android) ({
            searchExpanded = false
            onQuery("")
        }) else null,
        content = panel)
}
