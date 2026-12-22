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
import dev.mangaflow.data.chapterSourceMangaId
import dev.mangaflow.data.plugins.resolveScriptPage
import dev.mangaflow.data.plugins.materializeScriptPage
import dev.mangaflow.storage.DownloadStore
import kotlinx.coroutines.CancellationException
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
        var query by rememberSaveable { mutableStateOf("") }
        var kind by rememberSaveable { mutableStateOf(GalleryPageKind.ALL) }
        val keyboard = LocalSoftwareKeyboardController.current
        fun clearFilters() { query = ""; kind = GalleryPageKind.ALL }
        fun closeSearch() {
            keyboard?.hide()
            clearFilters()
            searching = false
        }
        BackHandler(searching, ::closeSearch)
        if (searching) {
            val requester = remember { FocusRequester() }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                MotionIconButton(onClick = ::closeSearch, modifier = Modifier.size(44.dp), tooltip = "返回画面收藏") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回画面收藏", Modifier.size(20.dp))
                }
                ReadingQueryField(query, { query = it }, "查找作品、章节或页码", requester, Modifier.weight(1f))
            }
            LaunchedEffect(requester) {
                requester.requestFocus()
                keyboard?.show()
            }
            if (kind != GalleryPageKind.ALL || remember(collections) { collections.hasBothPageKinds() }) {
                MotionTabs(kind.ordinal, GalleryPageKind.entries.map { it.label }, { kind = GalleryPageKind.entries[it] },
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    treatment = MotionTabTreatment.Soft, controlHeight = 44.dp)
            }
        } else Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("画面收藏", modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Row(Modifier.padding(start = 8.dp).weight(1f), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(collections.size.toString(), style = mangaMetricValueStyle(), color = colors.onSurfaceVariant)
                if (desktop) MotionSwap(removed, scaleContent = false) { entry ->
                    if (entry != null) Text("已移除《${entry.manga.title}》${pageCollectionLocation(entry)}",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!desktop && collections.isNotEmpty()) MotionIconButton(onClick = { searching = true },
                modifier = Modifier.size(44.dp), tooltip = "查找画面收藏") {
                Icon(Icons.Outlined.Search, "查找画面收藏", Modifier.size(20.dp))
            }
            MotionIconButton(onClick = dismiss, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.Close, "关闭画面收藏", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
        }
        if (desktop) {
            val settle = LocalMotionEnabled.current && removed != null && collections.isEmpty()
            Box(Modifier.fillMaxWidth().animateContentSize(if (settle) tween(MangaMotion.Content,
                easing = MangaMotion.EnterEasing) else snap())) {
                if (collections.isEmpty()) CatalogueState("还没有收藏的画面", "在阅读器点爱心，可以保存当前单页或一整组跨页。",
                    Modifier.padding(horizontal = 14.dp))
                else DesktopPageGallery(collections, repository, onOpen = { onOpen(it); dismiss() }, onRemove = { entry ->
                    removal = entry
                    onRemove(entry)
                })
            }
        } else {
            val terms = remember(query) { readingTerms(query) }
            val results = if (searching) rememberPageMatches(collections, terms, kind,
                compactPageTerms = platformKind == PlatformKind.ANDROID) else collections
            val allPages = rememberLazyListState()
            val position = if (terms.isEmpty() && kind == GalleryPageKind.ALL) allPages
                else key(terms, kind) { rememberLazyListState() }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp).navigationBarsPadding(), state = position,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                        EmptyMessage("没有符合条件的画面", "换个关键词，或查看全部收藏。", "清除筛选", ::clearFilters)
                    }
                    else -> items(results, key = PageCollection::key, contentType = { "picture" }) { collection ->
                        SwipeToRemove(onRemove = { onRemove(collection) }, label = "移除画面收藏") {
                            PageCollectionRow(collection, repository) {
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

private enum class GalleryPageKind(val label: String) { ALL("全部"), SINGLE("单页"), SPREAD("跨页") }
private val compactGalleryPage = Regex("第([0-9]+)页")

private fun List<PageCollection>.hasBothPageKinds() = any { it.spread } && any { !it.spread }

@Composable
private fun rememberCompactGalleryPageMatcher(terms: List<String>): ((PageCollection, String) -> Boolean)? {
    // The usual Chinese spelling has no spaces; use only the exact saved page endpoints.
    val pageTerms = remember(terms) {
        buildMap {
            for (term in terms) {
                val number = compactGalleryPage.matchEntire(term)?.groupValues?.get(1)?.toIntOrNull()
                if (number != null && number > 0) put(term, number - 1)
            }
        }
    }
    return if (pageTerms.isEmpty()) null else remember(pageTerms) {
        { entry, term ->
            val page = pageTerms[term]
            page != null && (page == entry.firstPage || page == entry.lastPage)
        }
    }
}

@Composable
private fun rememberPageMatches(
    collections: List<PageCollection>, terms: List<String>, kind: GalleryPageKind,
    compactPageTerms: Boolean = false,
): List<PageCollection>? {
    val pageMatcher = if (compactPageTerms) rememberCompactGalleryPageMatcher(terms) else null
    val matches = rememberReadingMatches(collections, terms, matchExtraTerm = pageMatcher) { entry ->
        entry.manga.readingSearchText(entry.chapter.title + " " + pageCollectionLocation(entry))
    } ?: return null
    return remember(matches, kind) {
        if (kind == GalleryPageKind.ALL) matches else matches.filter { it.spread == (kind == GalleryPageKind.SPREAD) }
    }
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
    onOpen: (PageCollection) -> Unit, onRemove: (PageCollection) -> Unit) {
    val window = LocalMangaWindow.current
    val columns = MangaLayout.columns(window.width, 4, 210.dp * window.fontScale, 16.dp, 22.dp)
    val allPages = rememberLazyGridState()
    val colors = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(GalleryPageKind.ALL) }
    val terms = remember(query) { readingTerms(query) }
    val filtering = terms.isNotEmpty() || kind != GalleryPageKind.ALL
    val grid = if (filtering) key(terms, kind) { rememberLazyGridState() } else allPages
    val placement = if (LocalMotionEnabled.current && !filtering)
        spring<IntOffset>(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null
    val matches = rememberPageMatches(collections, terms, kind, compactPageTerms = true)
    val hasBothKinds = remember(collections) { collections.hasBothPageKinds() }
    val boundedHeight = (window.height - 70.dp).coerceIn(1.dp, 780.dp)
    val pinFilters = boundedHeight >= 330.dp * window.fontScale
    val filters: @Composable () -> Unit = {
        val wide = fitsDesktopIndex(window.width, 610.dp)
        val showKinds = hasBothKinds || kind != GalleryPageKind.ALL
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth(if (wide && showKinds) .52f else 1f).align(Alignment.CenterVertically)) {
                CatalogueKeywordField(query, { query = it }, "查找作品、章节或页码", true)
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
                    CatalogueState("没有符合筛选的画面", "可以换一个作品名、章节名，或查看全部收藏。") {
                        MotionTextButton(onClick = { query = ""; kind = GalleryPageKind.ALL }) { Text("清除筛选") }
                    }
                } else if (filtering) item(key = "gallery-count", span = { GridItemSpan(maxLineSpan) }) {
                    Text(mangaNumberText("显示 ${matches.size} / ${collections.size} 项"),
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
                items(matches.orEmpty(), key = PageCollection::key,
                    span = { GridItemSpan(if (it.spread && columns > 1) 2 else 1) }) { entry ->
                    val actions = listOf(
                        DesktopMenuAction("阅读收藏画面", icon = Icons.AutoMirrored.Outlined.MenuBook) { onOpen(entry) },
                        DesktopMenuAction("移除画面收藏", icon = Icons.Outlined.DeleteOutline, destructive = true) { onRemove(entry) },
                    )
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
private fun PageCollectionRow(collection: PageCollection, repository: MangaRepository, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember(collection.key) { MutableInteractionSource() }
    val savedAt = remember(collection.savedAt) {
        if (collection.savedAt <= 0L) null else formatInstantMillis(collection.savedAt, "M月d日 HH:mm")
    }
    val pages = pageCollectionLocation(collection)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val previewWidth = (maxWidth * .38f).coerceIn(64.dp, 164.dp)
        val previewHeight = (previewWidth * .80f).coerceIn(60.dp, 112.dp)
        Row(Modifier.fillMaxWidth()
            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                onClickLabel = "阅读收藏画面", onClick = onClick)
            .motionPress(interaction, pressedScale = .99f)
            .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            CollectionPreview(collection, repository,
                Modifier.width(previewWidth).height(previewHeight).mangaCoverCard(9.dp, shadowRadius = 5.dp)
                    .background(colors.surfaceContainerLow))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(collection.manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), color = colors.onSurface,
                    style = MaterialTheme.typography.titleMedium, fontSize = 16.sp, lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(collection.chapter.title, color = colors.onSurfaceVariant,
                    fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(mangaNumberText(pages), color = colors.primary,
                    fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (savedAt != null) Text(mangaNumberText(savedAt), color = colors.onSurfaceVariant,
                    fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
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
    var scriptPreviews by remember(repository, collection.key) { mutableStateOf<List<Page>?>(null) }
    LaunchedEffect(repository, collection.key, script) {
        if (!script) return@LaunchedEffect
        try {
            val downloaded = DownloadStore.get(context).downloadedPages(collection.manga.id, collection.chapter.id)
            val values = downloaded ?: repository.cachedPages(owner, collection.chapter.id)
                ?: repository.pages(owner, collection.chapter.id)
            scriptPreviews = (collection.firstPage..collection.lastPage).map { index ->
                val page = values.getOrNull(index) ?: error("已收藏的图片页码暂不可用。")
                materializeScriptPage(context, owner, collection.chapter.id,
                    resolveScriptPage(context, owner, collection.chapter.id, page))
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { scriptPreviews = emptyList() }
    }
    val headers = remember(repository, collection.manga.id, collection.manga.sourceUrl, collection.chapter.id,
        collection.chapter.sourceId, collection.chapter.sourceMangaId) {
        if (collection.manga.sourceUrl == LOCAL_SOURCE_URL) emptyMap()
        else repository.imageHeaders(dev.mangaflow.data.chapterSourceMangaId(collection.manga.id, collection.chapter), collection.chapter.id)
    }
    val slots = if (collection.spread) listOf(0, 1) else listOf(0)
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
        order.forEach { slot ->
            val resolved = scriptPreviews?.getOrNull(slot)
            val savedUrl = collection.previewUrls.getOrNull(slot)?.takeIf(String::isNotBlank)
            val localImport = collection.manga.sourceUrl == LOCAL_SOURCE_URL &&
                savedUrl?.startsWith(LOCAL_PAGE_SCHEME) == true &&
                (platformKind == PlatformKind.ANDROID || platformKind == PlatformKind.DESKTOP)
            val url = when {
                script -> resolved?.url
                localImport -> {
                    // A missing page must not hide the other half of an imported spread.
                    var localUrl by remember(context, collection.key, slot) { mutableStateOf<String?>(null) }
                    LaunchedEffect(context, collection.key, slot) {
                        localUrl = try {
                            DownloadStore.get(context).localImportPreviewUri(
                                collection.manga.id, collection.chapter.id, collection.firstPage + slot)
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { null }
                    }
                    localUrl
                }
                else -> savedUrl
            }
            val index = collection.firstPage + slot
            val offlineUrl = if (url == null && offlinePreviewStore != null && offlineGeneration != null) {
                var local by remember(offlinePreviewStore, collection.manga, collection.chapter, index, offlineGeneration) {
                    mutableStateOf<String?>(null)
                }
                LaunchedEffect(offlinePreviewStore, collection.manga, collection.chapter, index, offlineGeneration) {
                    local = try {
                        offlinePreviewStore.downloadedPicturePreviewUri(collection.manga, collection.chapter, index, offlineGeneration)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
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
            var failed by remember(request) { mutableStateOf(false) }
            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                if (script && scriptPreviews == null) {
                    if (rememberDelayedBusy(true)) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                } else if (request == null || failed) Text("预览不可用", fontSize = 10.sp, lineHeight = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp), maxLines = 2)
                if (request != null) AsyncImage(model = request, contentDescription = "第 $pageNumber 页",
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
                    onError = { failed = true }, onSuccess = { failed = false })
            }
        }
    }
}
