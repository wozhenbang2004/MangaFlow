package dev.mangaflow.ui

import dev.mangaflow.experience.sourceNetwork

import dev.mangaflow.typography.MangaFontScene

import dev.mangaflow.ui.platform.*

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalAccessibilityManager
import dev.mangaflow.platform.LocalMangaContext as LocalContext
import dev.mangaflow.platform.*
import dev.mangaflow.platform.storage.applicationContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.CachePolicy
import coil3.request.crossfade
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.data.Page
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.data.chapterSourceMangaId
import dev.mangaflow.data.plugins.resolveScriptPage
import dev.mangaflow.data.plugins.materializeScriptPage
import dev.mangaflow.storage.DownloadStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import dev.mangaflow.storage.DownloadStore.Companion.LOCAL_PAGE_SCHEME
import dev.mangaflow.storage.DownloadStore.Companion.LOCAL_SOURCE_URL
import dev.mangaflow.storage.PageCollection
import dev.mangaflow.storage.ReadingMode
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress

@Composable
internal fun PageCollectionsSheet(
    collections: List<PageCollection>,
    repository: MangaRepository,
    onOpen: (PageCollection) -> Unit,
    onRemove: (PageCollection) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    var removal by remember { mutableStateOf<PageCollection?>(null) }
    val removed = remember(collections, removal) { removal?.takeIf { entry -> collections.none { it.key == entry.key } } }
    if (removed != null) {
        val accessibility = LocalAccessibilityManager.current
        LaunchedEffect(removed.key) {
            delay(accessibility?.calculateRecommendedTimeoutMillis(3000L, containsText = true) ?: 3000L)
            removal = null
        }
    }
    MotionBottomSheet(onDismissRequest = onDismiss, containerColor = colors.background, desktopWidth = 1050.dp) { dismiss ->
        var searching by rememberSaveable { mutableStateOf(false) }
        var largePreview by rememberSaveable { mutableStateOf(false) }
        var query by rememberSaveable { mutableStateOf("") }
        var kind by rememberSaveable { mutableStateOf(GalleryPageKind.ALL) }
        var workKey by rememberSaveable { mutableStateOf<String?>(null) }
        var enteredFromSearch by rememberSaveable { mutableStateOf(false) }
        val keyboard = LocalSoftwareKeyboardController.current
        val byWork = remember(collections) { collections.groupBy { it.galleryWorkKey() } }
        val focused = workKey?.let { byWork[it] }
        val pages = focused ?: collections
        val focusWork: ((PageCollection) -> Unit)? = if (focused == null && byWork.size > 1) { entry ->
            enteredFromSearch = searching
            if (searching) keyboard?.hide()
            workKey = entry.galleryWorkKey()
        } else null
        LaunchedEffect(workKey, focused == null) {
            if (workKey != null && focused == null) workKey = null
        }
        fun clearFilters() { query = ""; kind = GalleryPageKind.ALL }
        val leaveWorkFirst = focused != null && (!searching || enteredFromSearch)
        fun backOneLevel() {
            keyboard?.hide()
            if (leaveWorkFirst) workKey = null else {
                clearFilters()
                searching = false
            }
        }
        BackHandler(searching || focused != null, ::backOneLevel)
        if (searching) {
            val requester = remember { FocusRequester() }
            val backLabel = if (leaveWorkFirst) "返回搜索结果" else "退出查找"
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                MotionIconButton(onClick = ::backOneLevel, modifier = Modifier.size(48.dp), tooltip = backLabel) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, backLabel, Modifier.size(20.dp))
                }
                ReadingQueryField(query, { query = it }, "作品、章节或 12-20页", requester, Modifier.weight(1f))
            }
            LaunchedEffect(requester) {
                requester.requestFocus()
                keyboard?.show()
            }
            if (kind != GalleryPageKind.ALL || remember(pages) { pages.hasBothPageKinds() }) {
                MotionTabs(kind.ordinal, GalleryPageKind.entries.map { it.label }, { kind = GalleryPageKind.entries[it] },
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    treatment = MotionTabTreatment.Soft, controlHeight = 44.dp)
            }
        } else Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("画面收藏", modifier = Modifier.weight(1f, fill = false).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(start = 8.dp).weight(1f), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(collections.size.toString(), style = mangaMetricValueStyle(), color = colors.onSurfaceVariant)
                if (desktop) MotionSwap(removed, scaleContent = false) { entry ->
                    if (entry != null) Text("已移除《${entry.manga.title}》${pageCollectionLocation(entry)}",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!desktop && collections.isNotEmpty()) {
                val label = if (largePreview) "使用紧凑列表" else "使用大图预览"
                MotionIconButton(onClick = { largePreview = !largePreview }, modifier = Modifier.size(48.dp), tooltip = label) {
                    Icon(if (largePreview) Icons.Outlined.ViewList else Icons.Outlined.Photo, label, Modifier.size(20.dp))
                }
            }
            if (!desktop && collections.isNotEmpty()) MotionIconButton(onClick = { enteredFromSearch = false; searching = true },
                modifier = Modifier.size(48.dp), tooltip = "查找画面收藏") {
                Icon(Icons.Outlined.Search, "查找画面收藏", Modifier.size(20.dp))
            }
            MotionIconButton(onClick = dismiss, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.Close, "关闭画面收藏", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
        }
        if (focused != null) {
            val manga = focused.first().manga
            val source = manga.sourceName.ifBlank { sourceDisplayName(manga.sourceId) }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp).heightIn(min = 52.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(manga.title, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                        color = colors.onSurface, overflow = TextOverflow.Ellipsis)
                    Text(mangaNumberText("$source · 本作共 ${focused.size} 项"), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                MotionTextButton(onClick = { workKey = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("全部作品")
                }
            }
        }
        if (desktop) {
            val settle = LocalMotionEnabled.current && removed != null && collections.isEmpty()
            Box(Modifier.fillMaxWidth().animateContentSize(if (settle) tween(MangaMotion.Content,
                easing = MangaMotion.EnterEasing) else snap())) {
                if (collections.isEmpty()) CatalogueState("还没有收藏的画面", "在阅读器点爱心，可以保存当前单页或一整组跨页。",
                    Modifier.padding(horizontal = 14.dp))
                else DesktopPageGallery(collections, repository, workKey = workKey?.takeIf { focused != null },
                    focused = focused, focusWork = focusWork,
                    onOpen = { onOpen(it); dismiss() }, onRemove = { entry ->
                    removal = entry
                    onRemove(entry)
                })
            }
        } else {
            val terms = remember(query) { readingTerms(query) }
            val results = if (searching) rememberPageMatches(collections, terms, kind, focused) else pages
            val allPages = rememberLazyListState()
            // Keep both the unfiltered and the originating search viewport while drilling into a work.
            val previous = if (terms.isEmpty() && kind == GalleryPageKind.ALL) allPages
                else key(terms, kind) { rememberLazyListState() }
            val scoped = if (focused == null) previous else key(workKey, terms, kind) { rememberLazyListState() }
            val position = if (results == null) rememberLazyListState() else scoped
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp).navigationBarsPadding(), state = position,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (results != null && results.isNotEmpty() && (terms.isNotEmpty() || kind != GalleryPageKind.ALL))
                    item("page-match-count") {
                        Text(mangaNumberText("找到 ${results.size} 项 · 共 ${pages.size} 项"),
                            Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.labelMedium, color = colors.primary)
                    }
                when {
                    results == null -> item("finding-pictures") { GalleryPending() }
                    collections.isEmpty() -> item(key = "empty-pictures") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 36.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("还没有收藏的画面", style = MaterialTheme.typography.titleSmall)
                            Text("阅读时点爱心，保存单页或整组跨页。", style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant)
                        }
                    }
                    results.isEmpty() -> item("gallery-no-match") {
                        EmptyMessage("没有符合条件的画面", "输入 #12、#18-20 查找多段页码。", "清除筛选", ::clearFilters)
                    }
                    else -> items(results, key = PageCollection::key, contentType = { "picture" }) { collection ->
                        SwipeToRemove(onRemove = { onRemove(collection) }, label = "移除画面收藏") {
                            PageCollectionRow(collection, repository, focusWork, largePreview) {
                                onOpen(collection)
                                dismiss()
                            }
                        }
                    }
                }
            }
        }
    }
}

// Save a single unambiguous key even when either identifier contains punctuation.
private fun PageCollection.galleryWorkKey() = "${manga.sourceId.length}:${manga.sourceId}${manga.id}"

private enum class GalleryPageKind(val label: String) { ALL("全部"), SINGLE("单页"), SPREAD("跨页") }
private val pageExpression = Regex("""(?:第)?([0-9]+)(?:[-~至–—](?:第)?([0-9]+))?页|#([0-9]+)(?:[-~至–—]#?([0-9]+))?""")

private fun List<PageCollection>.hasBothPageKinds() = any { it.spread } && any { !it.spread }

private fun galleryPageRange(word: String): IntRange? {
    val match = pageExpression.matchEntire(word) ?: return null
    val first = match.groupValues[1].ifBlank { match.groupValues[3] }.toIntOrNull() ?: return null
    val last = match.groupValues[2].ifBlank { match.groupValues[4] }.ifBlank { first.toString() }.toIntOrNull() ?: return null
    if (first <= 0 || first > last) return null
    return (first - 1)..(last - 1)
}

@Composable
private fun rememberPageMatches(
    collections: List<PageCollection>, terms: List<String>, kind: GalleryPageKind, focused: List<PageCollection>?,
): List<PageCollection>? {
    val (words, ranges) = remember(terms) {
        val labels = mutableListOf<String>()
        val pages = mutableListOf<IntRange>()
        for (term in terms.distinct()) {
            // A comma joins explicit page selectors. Preserve punctuation in ordinary book titles.
            val parts = term.split(',', '、')
            val selectors = parts.mapNotNull(::galleryPageRange)
            if (selectors.size == parts.size) pages.addAll(selectors) else labels.add(term)
        }
        labels to pages
    }
    // A page expression always refers to the saved page, never a number in a title.
    val matches = if (words.isEmpty()) focused ?: collections else rememberReadingMatches(collections, words,
        keepPrevious = false) { entry ->
        entry.manga.readingSearchText(entry.chapter.title + " " + pageCollectionLocation(entry))
    } ?: return null
    val work = if (words.isNotEmpty()) focused?.firstOrNull()?.manga else null
    if (kind == GalleryPageKind.ALL && work == null && ranges.isEmpty()) return matches
    fun includes(entry: PageCollection): Boolean =
        (work == null || (entry.manga.id == work.id && entry.manga.sourceId == work.sourceId)) &&
            (kind == GalleryPageKind.ALL || entry.spread == (kind == GalleryPageKind.SPREAD)) &&
            (ranges.isEmpty() || ranges.any { entry.lastPage >= it.first && entry.firstPage <= it.last })
    if (matches.size < 256 && ranges.size <= 8) return remember(matches, kind, work?.sourceId, work?.id, ranges) {
        matches.filter(::includes)
    }
    val result = remember(matches, kind, work?.sourceId, work?.id, ranges) { mutableStateOf<List<PageCollection>?>(null) }
    LaunchedEffect(result) {
        result.value = withContext(Dispatchers.Default) {
            matches.filterIndexed { index, entry ->
                if (index % 64 == 0) ensureActive()
                includes(entry)
            }
        }
    }
    return result.value
}

@Composable
private fun GalleryPending() {
    Box(Modifier.fillMaxWidth().height(76.dp), contentAlignment = Alignment.Center) {
        if (rememberDelayedBusy(true)) MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    }
}

/** Single pages and real two-page spreads share a gallery in their saved order. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopPageGallery(collections: List<PageCollection>, repository: MangaRepository,
    workKey: String?, focused: List<PageCollection>?, focusWork: ((PageCollection) -> Unit)?,
    onOpen: (PageCollection) -> Unit, onRemove: (PageCollection) -> Unit) {
    val window = LocalMangaWindow.current
    val columns = MangaLayout.columns(window.width, 4, 210.dp * window.fontScale, 16.dp, 22.dp)
    val allPages = rememberLazyGridState()
    val colors = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(GalleryPageKind.ALL) }
    val terms = remember(query) { readingTerms(query) }
    val filtering = terms.isNotEmpty() || kind != GalleryPageKind.ALL
    val previous = if (filtering) key(terms, kind) { rememberLazyGridState() } else allPages
    val scoped = if (workKey == null) previous else key(workKey, terms, kind) { rememberLazyGridState() }
    val placement = if (LocalMotionEnabled.current && !filtering)
        spring<IntOffset>(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null
    val matches = rememberPageMatches(collections, terms, kind, focused)
    val grid = if (matches == null) rememberLazyGridState() else scoped
    val pages = focused ?: collections
    val hasBothKinds = remember(pages) { pages.hasBothPageKinds() }
    val headerHeight = if (focused != null) 122.dp else 70.dp
    val boundedHeight = (window.height - headerHeight).coerceIn(1.dp, 780.dp)
    val pinFilters = boundedHeight >= 330.dp * window.fontScale
    val filters: @Composable () -> Unit = {
        val wide = fitsDesktopIndex(window.width, 610.dp)
        val showKinds = hasBothKinds || kind != GalleryPageKind.ALL
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth(if (wide && showKinds) .52f else 1f).align(Alignment.CenterVertically)) {
                CatalogueKeywordField(query, { query = it }, "作品、章节或 12-20页", true)
            }
            if (showKinds) DesktopFilterOptions("画面类型", GalleryPageKind.entries.map { it.label }, kind.ordinal, true) {
                kind = GalleryPageKind.entries[it]
            }
        }
    }
    Column(Modifier.fillMaxWidth().heightIn(max = boundedHeight)) {
        if (pinFilters) Box(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, bottom = 9.dp)) { filters() }
        Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            LazyVerticalGrid(GridCells.Fixed(columns), state = grid,
                contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 5.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
                if (!pinFilters) item(key = "gallery-filters", span = { GridItemSpan(maxLineSpan) }) { filters() }
                if (matches == null) item(key = "gallery-pending", span = { GridItemSpan(maxLineSpan) }) { GalleryPending() }
                else if (matches.isEmpty()) item(key = "gallery-no-match", span = { GridItemSpan(maxLineSpan) }) {
                    CatalogueState("没有符合筛选的画面", "可用作品名加多段页码查找，例如“夏日 #12、#18-20”。") {
                        MotionTextButton(onClick = { query = ""; kind = GalleryPageKind.ALL }) { Text("清除筛选") }
                    }
                } else if (filtering) item(key = "gallery-count", span = { GridItemSpan(maxLineSpan) }) {
                    Text(mangaNumberText("显示 ${matches.size} / ${pages.size} 项"),
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
                items(matches.orEmpty(), key = PageCollection::key,
                    span = { GridItemSpan(if (it.spread && columns > 1) 2 else 1) }) { entry ->
                    val actions = buildList {
                        add(DesktopMenuAction("阅读收藏画面", icon = Icons.AutoMirrored.Outlined.MenuBook) { onOpen(entry) })
                        if (focusWork != null) add(DesktopMenuAction("只看本作", icon = Icons.Outlined.Search) { focusWork(entry) })
                        add(DesktopMenuAction("移除画面收藏", icon = Icons.Outlined.DeleteOutline, destructive = true) { onRemove(entry) })
                    }
                    val interaction = remember(entry.key) { MutableInteractionSource() }
                    Box(Modifier.animateItem(fadeInSpec = null, placementSpec = placement, fadeOutSpec = null)) {
                        DesktopContextMenuArea(actions) {
                            Column(Modifier.fillMaxWidth().clickable(interactionSource = interaction, indication = null,
                                role = Role.Button, onClickLabel = "阅读收藏画面", onClick = { onOpen(entry) })
                                .motionPress(interaction, pressedScale = .99f)) {
                                val ratio = if (!entry.spread) 1.24f else if (columns > 1) 2.55f else 1.72f
                                CollectionPreview(entry, repository, Modifier.fillMaxWidth().aspectRatio(ratio)
                                    .mangaCoverCard(8.dp, shadowRadius = 4.dp).background(colors.surfaceContainerLow))
                                Row(Modifier.fillMaxWidth().padding(top = 7.dp),
                                    verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(entry.manga.title, style = MaterialTheme.typography.titleMedium,
                                            fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), maxLines = 2,
                                            overflow = TextOverflow.Ellipsis)
                                        Text(entry.chapter.title, style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val date = remember(entry.savedAt) { if (entry.savedAt > 0L)
                                            formatInstantMillis(entry.savedAt, "M月d日 HH:mm") else null }
                                        Text(mangaNumberText(listOfNotNull(pageCollectionLocation(entry), date).joinToString("  ·  ")),
                                            style = mangaMetricValueStyle(), color = colors.onSurfaceVariant,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    DesktopMoreButton(actions, "收藏画面操作")
                                }
                            }
                        }
                    }
                }
            }
            Box(Modifier.matchParentSize()) {
                DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

private fun pageCollectionLocation(collection: PageCollection) = if (collection.spread)
    "第 ${collection.firstPage + 1}–${collection.lastPage + 1} 页 · 跨页" else "第 ${collection.firstPage + 1} 页"

@Composable
private fun PageCollectionRow(collection: PageCollection, repository: MangaRepository,
    focusWork: ((PageCollection) -> Unit)?, largePreview: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember(collection.key) { MutableInteractionSource() }
    val savedAt = remember(collection.savedAt) {
        if (collection.savedAt <= 0L) null else formatInstantMillis(collection.savedAt, "M月d日 HH:mm")
    }
    val title = collection.manga.title
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = (maxWidth * .35f).coerceIn(64.dp, 164.dp)
        val panoramic = largePreview || collection.spread || maxWidth < 240.dp
        val preview: @Composable () -> Unit = {
            val frame = when {
                largePreview -> Modifier.fillMaxWidth().height((maxWidth * if (collection.spread) .68f else 1.28f)
                    .coerceIn(144.dp, 408.dp))
                panoramic -> Modifier.fillMaxWidth().height((maxWidth * .52f).coerceIn(92.dp, 240.dp))
                else -> Modifier.width(width).height((width * 1.16f).coerceIn(96.dp, 156.dp))
            }
            CollectionPreview(collection, repository, frame.mangaCoverCard(10.dp, shadowRadius = 4.dp)
                .background(colors.surfaceContainerLow))
        }
        val info: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), color = colors.onSurface,
                    style = MaterialTheme.typography.titleMedium, fontSize = 16.sp, lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(collection.chapter.title, color = colors.onSurfaceVariant,
                    fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(mangaNumberText(pageCollectionLocation(collection)), color = colors.primary,
                    style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (savedAt != null || focusWork != null) Row(Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(mangaNumberText(savedAt.orEmpty()), Modifier.weight(1f), color = colors.onSurfaceVariant,
                        fontSize = 11.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (focusWork != null) MotionTextButton(onClick = { focusWork(collection) },
                        modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text("只看本作", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        val target = Modifier.fillMaxWidth().clickable(interactionSource = interaction, indication = null,
            role = Role.Button, onClickLabel = "阅读收藏画面", onClick = onClick)
            .motionPress(interaction, pressedScale = .99f).padding(vertical = 12.dp)
            .then(if (LocalMotionEnabled.current) Modifier.animateContentSize(tween(MangaMotion.Content,
                easing = MangaMotion.EnterEasing)) else Modifier)
        if (panoramic) Column(target, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            preview()
            info()
        } else Row(target, horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            preview()
            Box(Modifier.weight(1f)) { info() }
        }
    }
}

@Composable
private fun CollectionPreview(collection: PageCollection, repository: MangaRepository, modifier: Modifier) {
    val context = LocalContext.current
    val owner = chapterSourceMangaId(collection.manga.id, collection.chapter)
    val script = remember(owner, collection.chapter.id) {
        SourceKeys.decodeChapter(owner, collection.chapter.id).sourceId.startsWith("js_")
    }
    suspend fun savedScriptPages(): List<Page?> {
        val pages = DownloadStore.get(context).downloadedPages(collection.manga.id, collection.chapter.id)
            ?: repository.cachedPages(owner, collection.chapter.id)
            ?: repository.pages(owner, collection.chapter.id)
        return (collection.firstPage..collection.lastPage).map { pages.getOrNull(it) }
    }
    suspend fun reloadMissingSlot(slot: Int): Page? {
        val index = collection.firstPage + slot
        val chapterId = collection.chapter.id
        val saved = DownloadStore.get(context).downloadedPages(collection.manga.id, chapterId)?.getOrNull(index)
            ?: repository.cachedPages(owner, chapterId)?.getOrNull(index)
        if (saved != null || collection.manga.sourceUrl == LOCAL_SOURCE_URL) return saved
        return repository.pages(owner, chapterId, forceRefresh = true).getOrNull(index)
    }
    // Keep only the one or two saved entries. One missing half must not discard its neighbour.
    var originals by remember(repository, owner, collection.key) { mutableStateOf<List<Page?>?>(null) }
    LaunchedEffect(repository, owner, collection.key, script) {
        if (!script) return@LaunchedEffect
        originals = try {
            savedScriptPages()
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { emptyList() }
    }
    val headers = remember(repository, collection.manga.id, collection.manga.sourceUrl, collection.chapter.id,
        collection.chapter.sourceId, collection.chapter.sourceMangaId) {
        if (collection.manga.sourceUrl == LOCAL_SOURCE_URL) emptyMap()
        else repository.imageHeaders(dev.mangaflow.data.chapterSourceMangaId(collection.manga.id, collection.chapter), collection.chapter.id)
    }
    val slots = 0..(if (collection.spread) 1 else 0)
    val offlinePreviewStore = if (!script && collection.manga.sourceId == "copy" &&
        (platformKind == PlatformKind.ANDROID || platformKind == PlatformKind.DESKTOP) &&
        slots.any { collection.previewUrls.getOrNull(it).isNullOrBlank() }) {
        // The application owns this store already; this view only observes its published entry.
        remember(context) { DownloadStore.get(context) }
    } else null
    val offlineGeneration = if (offlinePreviewStore != null) {
        val generations = remember(offlinePreviewStore, collection.manga, collection.chapter) {
            offlinePreviewStore.observePicturePreviewGeneration(collection.manga, collection.chapter)
        }
        generations.collectAsStateWithLifecycle(initialValue = null).value
    } else null
    val order = if (collection.spread && collection.mode == ReadingMode.RIGHT_TO_LEFT) slots.reversed() else slots
    Row(modifier, horizontalArrangement = Arrangement.Absolute.Left, verticalAlignment = Alignment.CenterVertically) {
        for (slot in order) key(repository, owner, collection.key, slot) {
            var attempt by remember { mutableStateOf(0) }
            var resolved by remember(attempt) { mutableStateOf<Page?>(null) }
            var resolving by remember(attempt) { mutableStateOf(script) }
            if (script && originals != null) LaunchedEffect(attempt, originals) {
                resolved = try {
                    val page = originals?.getOrNull(slot)
                        ?: if (attempt > 0) reloadMissingSlot(slot) else null
                    page?.let {
                        materializeScriptPage(context, owner, collection.chapter.id,
                            resolveScriptPage(context, owner, collection.chapter.id, it))
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
                resolving = false
            }
            val savedUrl = collection.previewUrls.getOrNull(slot)?.takeIf(String::isNotBlank)
            val localImport = collection.manga.sourceUrl == LOCAL_SOURCE_URL &&
                savedUrl?.startsWith(LOCAL_PAGE_SCHEME) == true &&
                (platformKind == PlatformKind.ANDROID || platformKind == PlatformKind.DESKTOP)
            var locating by remember(attempt, localImport, savedUrl) { mutableStateOf(localImport) }
            val url = when {
                script -> resolved?.url
                localImport -> {
                    // A missing page must not hide the other half of an imported spread.
                    var localUrl by remember(context, savedUrl, attempt) { mutableStateOf<String?>(null) }
                    LaunchedEffect(context, savedUrl, attempt) {
                        localUrl = try {
                            DownloadStore.get(context).localImportPreviewUri(
                                collection.manga.id, collection.chapter.id, collection.firstPage + slot)
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { null }
                        locating = false
                    }
                    localUrl
                }
                else -> savedUrl
            }
            val index = collection.firstPage + slot
            val useDownload = url == null && offlinePreviewStore != null && offlineGeneration != null
            var readingDisk by remember(attempt, useDownload, offlineGeneration) { mutableStateOf(useDownload) }
            val offlineUrl = if (url == null && offlinePreviewStore != null && offlineGeneration != null) {
                var local by remember(offlinePreviewStore, collection.manga, collection.chapter, index, offlineGeneration, attempt) {
                    mutableStateOf<String?>(null)
                }
                LaunchedEffect(offlinePreviewStore, collection.manga, collection.chapter, index, offlineGeneration, attempt) {
                    local = try {
                        offlinePreviewStore.downloadedPicturePreviewUri(collection.manga, collection.chapter, index, offlineGeneration)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                    readingDisk = false
                }
                local
            } else null
            val pageNumber = index + 1
            val request = if (offlineUrl != null) {
                remember(context, offlineUrl, offlineGeneration) {
                    ImageRequest.Builder(imagePlatformContext(context)).data(offlineUrl)
                        .memoryCacheKey("gallery-download:$offlineGeneration:$offlineUrl")
                        .diskCachePolicy(CachePolicy.DISABLED).networkCachePolicy(CachePolicy.DISABLED)
                        .crossfade(0).build()
                }
            } else remember(context, url, headers, resolved?.headers) {
                url?.let {
                    ImageRequest.Builder(imagePlatformContext(context)).data(it)
                        .sourceNetwork(dev.mangaflow.data.SourceKeys.decodeChapter(dev.mangaflow.data.chapterSourceMangaId(collection.manga.id, collection.chapter), collection.chapter.id).sourceId)
                        .httpHeaders(NetworkHeaders.Builder().apply {
                            headers.forEach { (name, value) -> set(name, value) }
                            resolved?.headers.orEmpty().forEach { (name, value) -> set(name, value) }
                        }.build()).crossfade(0).build()
                }
            }
            var failed by remember(request, attempt) { mutableStateOf(false) }
            val waiting = resolving || locating || readingDisk
            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                if (waiting) {
                    if (rememberDelayedBusy(true)) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                } else if (request == null || failed) {
                    val label = "重试第 $pageNumber 页预览"
                    val retryable = script || localImport || request != null || useDownload
                    if (retryable) MotionIconButton(onClick = { attempt++ }, modifier = Modifier.size(48.dp), tooltip = label) {
                        Icon(Icons.Outlined.Refresh, label, Modifier.size(20.dp))
                    } else Text("第 $pageNumber 页暂无预览", fontSize = 11.sp, lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else key(request, attempt) {
                    AsyncImage(model = request, contentDescription = "第 $pageNumber 页",
                        contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(), onError = { failed = true })
                }
            }
        }
    }
}
