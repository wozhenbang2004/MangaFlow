package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.CatalogueState
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.CompactSearchResumeButton
import dev.mangaflow.ui.CompactSearchWorkLayout
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.paneChange
import dev.mangaflow.ui.rememberReadingMatches
import dev.mangaflow.ui.searchMatchText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class ShelfSection(val label: String) {
    ALL("全部"), READING("续读"), WAITING("待开始"), FOLLOWED("追更"), UPDATED("有更新"),
    BOOKMARKS("有书签"), OFFLINE("离线"), LOCAL("本地"), FAILED("检查失败"),
}

private enum class NovelShelfOrder(val label: String) {
    RECENT("最近阅读"), ADDED("最近加入"), TITLE("书名顺序"), UPDATED("有更新优先")
}

private class ShelfFacts(library: NovelLibraryState) {
    val offline = library.downloads.groupingBy { it.book.key }.eachCount()
    val bookmarked = library.bookmarks.groupingBy { it.book.key }.eachCount()
    val read = buildSet {
        library.progress.forEach { add(it.book.key) }
        library.chapterProgress.forEach { add(it.book.key) }
    }
}

/** Old libraries can have thousands of chapter records for just a handful of books.
 * The default wall can show books and their latest positions before these counts are ready. */
@Composable
private fun rememberShelfFacts(library: NovelLibraryState): ShelfFacts? {
    val facts = remember(library.progress, library.chapterProgress, library.downloads, library.bookmarks) {
        val size = library.progress.size + library.chapterProgress.size + library.downloads.size + library.bookmarks.size
        mutableStateOf(if (size <= 256) ShelfFacts(library) else null)
    }
    if (facts.value == null) LaunchedEffect(facts) {
        facts.value = withContext(Dispatchers.Default) { ShelfFacts(library) }
    }
    return facts.value
}

@Composable
internal fun NovelShelf(
    library: NovelLibraryState, positions: Map<NovelBookKey, NovelCheckpoint>,
    following: Map<NovelBookKey, NovelFollowResult>, localId: String, sourceLabel: (String) -> String,
    terms: List<String>, inset: Dp, backdrop: HazeState, active: Boolean,
    clear: () -> Unit, onImport: () -> Unit, canImport: Boolean, importRevision: Int?,
    onOpen: (NovelBook) -> Unit, onResume: (NovelCheckpoint) -> Unit,
    onRetryFollowing: (Map<NovelBookKey, NovelFollowResult>) -> Unit,
    onRepairLocal: ((String) -> Unit)?, onDiscover: () -> Unit,
) {
    var filterName by rememberSaveable { mutableStateOf(ShelfSection.ALL.name) }
    val filter = ShelfSection.valueOf(filterName)
    var sort by rememberSaveable { mutableStateOf(NovelShelfOrder.RECENT.name) }
    var list by rememberSaveable { mutableStateOf(false) }
    val order = NovelShelfOrder.valueOf(sort)
    if (library.saved.isEmpty()) {
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            val supported = platformKind != PlatformKind.IOS
            CatalogueState("书架还没有轻小说", if (supported) "从发现页加入喜欢的版本，或从本机、网盘导入 TXT 和 EPUB。"
                else "从发现页把喜欢的版本加入书架。",
                Modifier.widthIn(max = 560.dp).padding(horizontal = inset)) {
                MotionButton(onDiscover, enabled = active) { Text("去发现") }
                if (supported) MotionTextButton(onImport, enabled = canImport) { Text("导入小说") }
            }
        }
        return
    }
    val facts = rememberShelfFacts(library)
    val offline = facts?.offline.orEmpty()
    val read = facts?.read.orEmpty()
    val bookmarked = facts?.bookmarked.orEmpty()
    val context = LocalMangaContext.current
    val localKeys = remember(library.saved, localId) {
        library.saved.asSequence().filter { it.sourceId == localId }.map { it.key }.toSet()
    }
    var checkedLocal by remember(context, localKeys, importRevision) { mutableStateOf<Set<NovelBookKey>?>(null) }
    val checkingLocal = localKeys.isNotEmpty() && checkedLocal == null
    val missing = checkedLocal.orEmpty()
    LaunchedEffect(context, localKeys, importRevision) {
        if (importRevision == null) return@LaunchedEffect
        checkedLocal = if (localKeys.isEmpty()) emptySet() else novelResult {
            LocalNovelSource(context).missingCopies(localKeys)
        }.getOrDefault(localKeys)
    }
    val highlight = remember(terms) { terms.joinToString(" ") }
    val matches = rememberReadingMatches(library.saved, terms, positions, keepPrevious = false) {
        it.searchFields(sourceLabel(it.sourceId), positions[it.key]?.chapter)
    }
    // Per-book checks publish several intermediate states. Only a change to the
    // relevant membership set should move a tile or re-sort a large collection.
    val owners = remember(library.saved, library.restoreEpoch) { library.saved.associateBy { it.key } }
    val checks = remember(following, owners, library.following, library.restoreEpoch) {
        following.filter { (key, result) -> key in library.following && owners[key] === result.observed }
    }
    val updated = remember(checks) { checks.filterValues { it.updated }.keys }
    val failed = remember(checks) { checks.filterValues { it.problem != null && !it.checking } }
    val remaining = remember(checks) { checks.values.count { it.checking } }
    val lastChecked = remember(library.followHistory) {
        val now = wallTimeMillis()
        library.followHistory.values.maxOfOrNull { it.latest.at.takeIf { stamp -> stamp <= now } ?: 0L }
            ?.takeIf { it > 0L }?.let { formatInstantMillis(it, "MM-dd HH:mm") }
    }
    val sections = remember(filter == ShelfSection.FAILED, library.following, localId) {
        if (filter == ShelfSection.FAILED || library.following.any { it.sourceId != localId }) ShelfSection.entries
        else ShelfSection.entries.dropLast(1)
    }
    fun includes(key: NovelBookKey, section: ShelfSection): Boolean {
        return when (section) {
            ShelfSection.ALL -> true
            ShelfSection.READING -> key in positions && key !in missing && !(checkingLocal && key.sourceId == localId)
            ShelfSection.WAITING -> key !in read && key !in missing && !(checkingLocal && key.sourceId == localId)
            ShelfSection.FOLLOWED -> key.sourceId != localId && key in library.following
            ShelfSection.UPDATED -> key in updated
            ShelfSection.BOOKMARKS -> key in bookmarked
            ShelfSection.OFFLINE -> if (key.sourceId == localId) !checkingLocal && key !in missing else key in offline
            ShelfSection.LOCAL -> key.sourceId == localId
            ShelfSection.FAILED -> key in failed
        }
    }
    // Follow checks update independently. Count the two changing sections from
    // their keys instead of walking every shelf section for every reply.
    val counts = if (facts == null || checkingLocal || matches == null) null else {
        val matched = remember(matches, owners) {
            if (matches === library.saved) owners.keys else matches.mapTo(mutableSetOf()) { it.key }
        }
        val totals = remember(matches, positions.keys, read, bookmarked.keys, library.following, offline.keys,
            localId, missing, sections) {
            val fixed = sections.filter { it != ShelfSection.UPDATED && it != ShelfSection.FAILED }
            val result = IntArray(ShelfSection.entries.size)
            for (book in matches) {
                val key = book.key
                for (section in fixed) if (includes(key, section)) result[section.ordinal]++
            }
            result
        }
        remember(totals, matched, updated, failed.keys) {
            sections.map { section ->
                when (section) {
                    ShelfSection.UPDATED -> updated.count { it in matched }
                    ShelfSection.FAILED -> failed.keys.count { it in matched }
                    else -> totals[section.ordinal]
                }
            }
        }
    }
    // All orders are stable. Switching sections or completing a local file
    // check can reuse the same ordered shelf, including title/time ties.
    val ordered = remember(matches, order, positions.takeIf { order == NovelShelfOrder.RECENT },
        updated.takeIf { order == NovelShelfOrder.UPDATED }) {
        val books = matches.orEmpty()
        when (order) {
            NovelShelfOrder.RECENT -> if (positions.isEmpty()) books else {
                val recent = mutableListOf<Pair<NovelBook, Long>>()
                val remaining = mutableListOf<NovelBook>()
                for (book in books) {
                    val point = positions[book.key]
                    if (point != null) recent.add(book to point.updatedAt) else remaining.add(book)
                }
                recent.sortByDescending { it.second }
                buildList(books.size) {
                    recent.forEach { add(it.first) }
                    addAll(remaining)
                }
            }
            NovelShelfOrder.ADDED -> books
            NovelShelfOrder.TITLE -> books.sortedWith { a, b -> a.title.compareTo(b.title, ignoreCase = true) }
            NovelShelfOrder.UPDATED -> if (updated.isEmpty()) books else {
                val (fresh, remaining) = books.partition { it.key in updated }
                fresh + remaining
            }
        }
    }
    val visible = remember(ordered, filter, positions.keys.takeIf { filter == ShelfSection.READING },
        read.takeIf { filter == ShelfSection.WAITING }, bookmarked.keys.takeIf { filter == ShelfSection.BOOKMARKS },
        library.following.takeIf { filter == ShelfSection.FOLLOWED }, offline.keys.takeIf { filter == ShelfSection.OFFLINE },
        missing.takeIf { filter == ShelfSection.READING || filter == ShelfSection.WAITING || filter == ShelfSection.OFFLINE },
        localId, checkingLocal && (filter == ShelfSection.OFFLINE || filter == ShelfSection.READING || filter == ShelfSection.WAITING),
        updated.takeIf { filter == ShelfSection.UPDATED }, failed.keys.takeIf { filter == ShelfSection.FAILED }) {
        if (filter == ShelfSection.ALL) ordered else ordered.filter { includes(it.key, filter) }
    }
    Column(Modifier.fillMaxSize()) {
        val targets = if (filter != ShelfSection.FAILED) emptyMap() else remember(visible, failed) {
            visible.mapNotNull { book -> failed[book.key]?.let { book.key to it } }.toMap()
        }
        NovelShelfControls(sections, filter, counts, order, list, active, backdrop, inset,
            onFilter = { filterName = it.name }, onOrder = { sort = it.name }, onLayout = { list = !list },
            retries = targets.size, onRetry = { onRetryFollowing(targets) })
        val showFollow = filter == ShelfSection.FOLLOWED || filter == ShelfSection.UPDATED || filter == ShelfSection.FAILED
        if (remaining > 0 || failed.isNotEmpty() || showFollow && library.following.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
                val message = when {
                    remaining > 0 -> "正在核对末卷 · 剩余 $remaining 本"
                    lastChecked == null -> "首次联网检查将记录末卷与末章"
                    else -> "最近核对 $lastChecked"
                }
                Text(if (updated.isEmpty()) message else "$message · ${updated.size} 本待查看",
                    Modifier.weight(1f).padding(vertical = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (failed.isNotEmpty() && filter != ShelfSection.FAILED && remaining == 0) {
                    MotionTextButton({ filterName = ShelfSection.FAILED.name }, enabled = active,
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("失败 ${failed.size} 本", color = MaterialTheme.colorScheme.error, maxLines = 1)
                    }
                }
            }
        }
        val positionsByFilter = key(order) { List(ShelfSection.entries.size) { rememberLazyGridState() } }
        val grid = if (terms.isEmpty()) positionsByFilter[filter.ordinal]
            else key(filter, order, terms) { rememberLazyGridState() }
        val covers = remember(grid) { NovelCoverWindow(grid) }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            when {
                matches == null -> QuietLoading("正在查找书架")
                facts == null && (filter == ShelfSection.OFFLINE || filter == ShelfSection.BOOKMARKS ||
                    filter == ShelfSection.WAITING) -> QuietLoading("正在整理书架记录")
                visible.isEmpty() && matches.isEmpty() -> NovelNoMatches(clear)
                visible.isEmpty() && checkingLocal && (filter == ShelfSection.OFFLINE || filter == ShelfSection.READING ||
                    filter == ShelfSection.WAITING) -> QuietLoading("正在核对本机副本")
                visible.isEmpty() -> EmptyMessage(when (filter) {
                    ShelfSection.READING -> "暂无可续读的作品"
                    ShelfSection.WAITING -> "书架里没有待开始的作品"
                    ShelfSection.FOLLOWED -> "暂无追更作品"
                    ShelfSection.BOOKMARKS -> "暂无带书签的作品"
                    ShelfSection.LOCAL -> if (terms.isEmpty()) "暂无本地小说" else "本地小说中没有匹配项"
                    ShelfSection.UPDATED -> "暂无已检测到更新的作品"
                    ShelfSection.FAILED -> "当前没有检查失败的作品"
                    else -> "暂无离线作品"
                }, when (filter) {
                    ShelfSection.READING -> "阅读后可从这里回到上次的位置。"
                    ShelfSection.WAITING -> "这里收录书架中尚无阅读记录的作品。"
                    ShelfSection.FOLLOWED -> "在作品详情里开启追更。"
                    ShelfSection.BOOKMARKS -> "在阅读器添加段落书签，即可从作品目录直接跳转。"
                    ShelfSection.LOCAL -> if (platformKind == PlatformKind.IOS) "当前设备不支持本地小说导入。"
                        else "本机文件可多选，网盘每次导入一本。移出书架的副本可在下载页重新加入。"
                    ShelfSection.UPDATED -> "在作品详情里开启追更后，点击书架上方的刷新按钮检查更新。"
                    ShelfSection.FAILED -> "重试中的作品可在追更里查看。"
                    else -> if (platformKind == PlatformKind.IOS) "可在目录中下载章节。"
                        else "从本机或网盘导入文件，或在目录中下载章节。"
                }, when {
                    filter == ShelfSection.FAILED -> "查看追更"
                    filter == ShelfSection.LOCAL && terms.isEmpty() && canImport -> "导入小说"
                    else -> "查看全部"
                }) {
                    when {
                        filter == ShelfSection.FAILED -> filterName = ShelfSection.FOLLOWED.name
                        filter == ShelfSection.LOCAL && terms.isEmpty() && canImport -> onImport()
                        else -> filterName = ShelfSection.ALL.name
                    }
                }
                else -> {
                    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val room = maxWidth - inset * 2
                    val gap = if (room >= 740.dp) 16.dp else 12.dp
                    val columns = if (list) {
                        if (room >= 860.dp * scale) 2 else 1
                    } else MangaLayout.columns(maxWidth, 8,
                        (if (room >= 640.dp) 146.dp else 90.dp) * scale, gap, inset)
                    val compact = room < 480.dp * scale
                    val wide = platformKind == PlatformKind.DESKTOP || room >= 640.dp
                    val first = visible.first().key
                    val spotlight = terms.isEmpty() && order == NovelShelfOrder.RECENT &&
                        (filter == ShelfSection.ALL || filter == ShelfSection.READING) &&
                        first in positions && first !in missing && first !in failed && first !in updated &&
                        !(checkingLocal && first.sourceId == localId)
                    LazyVerticalGrid(GridCells.Fixed(columns), modifier = Modifier.fillMaxSize().paneChange(filter),
                        state = grid, contentPadding = PaddingValues(horizontal = inset, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalArrangement = Arrangement.spacedBy(if (list) 4.dp else 16.dp)) {
                        itemsIndexed(visible, key = { _, book -> book.key.homeResumeKey() },
                            span = if (spotlight) ({ i, _ -> GridItemSpan(if (i == 0) maxLineSpan else 1) }) else null,
                            contentType = { i, _ -> if (spotlight && i == 0) "resume" else if (list) "list" else "wall" }) { index, book ->
                            val key = book.key
                            val loadCover = active && covers.includes(index)
                            val unavailable = key in missing
                            val verifying = checkingLocal && key.sourceId == localId
                            val position = positions[key]?.takeUnless { unavailable || verifying }
                            val followed = key in library.following
                            val check = checks[key]
                            val count = offline[key] ?: 0
                            val marks = bookmarked[key] ?: 0
                            val note = when {
                                check?.checking == true -> "检查更新中"
                                check?.problem != null -> check.problem
                                check?.updated == true -> check.history?.pendingNotice()?.let {
                                    "有更新 · ${it.volume} · ${it.title}"
                                } ?: "有更新"
                                unavailable -> "本机副本缺失"
                                verifying -> "正在核对本机副本"
                                filter == ShelfSection.BOOKMARKS && marks > 0 -> "$marks 枚段落书签"
                                book.sourceId == localId -> null
                                count > 0 -> if (followed) "追更 · 已存 $count 章" else "已存 $count 章"
                                followed -> "追更中"
                                else -> null
                            }
                            if (spotlight && index == 0 && position != null) {
                                NovelResumeSpotlight(book, position, sourceLabel(book.sourceId), active,
                                    { onOpen(book) }, onResume, status = note, loadCover = loadCover)
                                return@itemsIndexed
                            }
                            val byline = listOf(sourceLabel(book.sourceId), book.author).distinct()
                                .filter(String::isNotBlank).joinToString(" · ")
                            val failure = failed[key]
                            val error = unavailable || failure != null
                            val action = when {
                                unavailable && onRepairLocal != null ->
                                    ActionMenuEntry("重选原件", icon = Icons.Outlined.FileOpen) { onRepairLocal(book.id) }
                                failure != null -> ActionMenuEntry("重试追更", icon = Icons.Outlined.Refresh) {
                                    onRetryFollowing(mapOf(key to failure))
                                }
                                else -> null
                            }
                            if (list) NovelShelfLine(book, byline, highlight, note, error, position, compact,
                                active, action, onOpen, onResume, loadCover)
                            else NovelBookCard(book, byline, note, position, wide, active, { onOpen(book) }, onResume,
                                highlight = highlight, accent = check?.updated == true, error = error, action = action,
                                loadCover = loadCover)
                        }
                    }
                    if (platformKind == PlatformKind.DESKTOP) DesktopVerticalScrollbar(grid,
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
                }
            }
        }
    }
}

@Composable
private fun NovelShelfControls(
    sections: List<ShelfSection>, selected: ShelfSection, counts: List<Int>?, order: NovelShelfOrder, list: Boolean,
    active: Boolean, backdrop: HazeState, inset: Dp, onFilter: (ShelfSection) -> Unit, onOrder: (NovelShelfOrder) -> Unit,
    onLayout: () -> Unit, retries: Int, onRetry: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = inset)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val full = maxWidth >= (sections.size * 56 + 180).dp * scale + (if (retries > 0) 44.dp else 0.dp)
        val layoutButton = maxWidth >= (if (retries > 0) 408.dp else 364.dp) * scale
        val orderLabel = maxWidth >= 680.dp * scale
        val spare = maxWidth - 88.dp - (if (layoutButton) 44.dp else 0.dp) - (if (retries > 0) 44.dp else 0.dp)
        val quick = when {
            full -> sections
            spare >= 370.dp * scale -> listOf(ShelfSection.ALL, ShelfSection.READING, ShelfSection.WAITING,
                ShelfSection.FOLLOWED, ShelfSection.UPDATED)
            spare >= 296.dp * scale -> listOf(ShelfSection.ALL, ShelfSection.READING, ShelfSection.WAITING,
                ShelfSection.UPDATED)
            spare < 180.dp * scale -> listOf(ShelfSection.ALL, ShelfSection.READING)
            else -> listOf(ShelfSection.ALL, ShelfSection.READING, ShelfSection.WAITING)
        }
        // Keep "全部" available even when a less common condition is selected from the menu.
        val shown = if (selected in quick) quick else quick.dropLast(1) + selected
        val totals = counts?.let { all -> shown.map { all[sections.indexOf(it)] } }
        var filtering by remember(active, full) { mutableStateOf(false) }
        var sorting by remember(active, layoutButton) { mutableStateOf(false) }
        val layoutLabel = if (list) "切换到封面墙" else "切换到图文列表"
        val layoutIcon = if (list) Icons.Outlined.GridView else Icons.Outlined.ViewList
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val labels = shown.map { it.label }
            val compact = !full && spare < 74.dp * scale * shown.size
            CollectionTabs(labels.map { if (compact && it == ShelfSection.FAILED.label) "失败" else it },
                shown.indexOf(selected), { onFilter(shown[it]) }, Modifier.weight(1f), counts = totals,
                unit = "本", descriptions = labels, enabled = active && !filtering && !sorting)
            if (retries > 0) {
                val retry = "重试 $retries 本检查失败的作品"
                MotionIconButton(onRetry, Modifier.size(44.dp), enabled = active, tooltip = retry) {
                    Icon(Icons.Outlined.Refresh, retry, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.error)
                }
            }
            if (!full) Box {
                val label = "书架筛选 · ${selected.label}"
                MotionIconButton({ filtering = true }, Modifier.size(44.dp), enabled = active, tooltip = label) {
                    Icon(Icons.Outlined.FilterList, label, Modifier.size(20.dp),
                        tint = if (selected != ShelfSection.ALL) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
                AnchoredActionMenu(filtering, if (filtering) sections.mapIndexed { index, section ->
                    val title = counts?.let { "${section.label} · ${it[index]} 本" } ?: section.label
                    ActionMenuEntry(title, selected = selected == section) { onFilter(section) }
                } else emptyList(), onDismiss = { filtering = false }, backdrop = backdrop)
            }
            if (layoutButton) MotionIconButton(onLayout, Modifier.size(44.dp), enabled = active, tooltip = layoutLabel) {
                Icon(layoutIcon, layoutLabel, Modifier.size(20.dp))
            }
            Box {
                val description = if (layoutButton) "书架排序 · ${order.label}" else "排序和布局 · ${order.label}"
                if (orderLabel) MotionTextButton({ sorting = true }, enabled = active,
                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Sort, null, Modifier.size(18.dp))
                    Text(order.label, Modifier.padding(start = 6.dp), maxLines = 1)
                } else MotionIconButton({ sorting = true }, Modifier.size(44.dp), enabled = active,
                    tooltip = description) {
                    Icon(Icons.AutoMirrored.Outlined.Sort, description, Modifier.size(20.dp))
                }
                AnchoredActionMenu(sorting, if (sorting) buildList {
                    for (option in NovelShelfOrder.entries) {
                        add(ActionMenuEntry(option.label, selected = option == order) { onOrder(option) })
                    }
                    if (!layoutButton) add(ActionMenuEntry(layoutLabel, icon = layoutIcon, onClick = onLayout))
                } else emptyList(), onDismiss = { sorting = false }, backdrop = backdrop)
            }
        }
    }
}

@Composable
private fun NovelShelfLine(
    book: NovelBook, byline: String, highlight: String, note: String?, error: Boolean, position: NovelCheckpoint?,
    compact: Boolean, active: Boolean, action: ActionMenuEntry?, onOpen: (NovelBook) -> Unit,
    onResume: (NovelCheckpoint) -> Unit, loadCover: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val cover = if (compact) 68.dp else 84.dp
    val input = remember(book.key) { MutableInteractionSource() }
    val focused by input.collectIsFocusedAsState()
    val hover = if (platformKind == PlatformKind.DESKTOP) input.collectIsHoveredAsState().value else false
    val fill = when {
        focused -> colors.primary.copy(alpha = .12f)
        hover -> colors.onSurface.copy(alpha = .06f)
        else -> Color.Transparent
    }
    val open = { onOpen(book) }
    NovelBookCommands(book, active, false, open, position, null, onResume, action, null, showButton = false) { manage, more ->
        CompactSearchWorkLayout(modifier = Modifier.fillMaxWidth().background(fill, RoundedCornerShape(10.dp))
            .novelWorkClick(input, active, "打开作品目录", open, manage).padding(vertical = 8.dp),
            cover = {
                NovelCover(book, Modifier.size(cover, cover * 1.5f).mangaCoverCard(9.dp, 5.dp),
                    canRetry = active, load = loadCover)
            },
            identity = {
                Text(searchMatchText(book.title, highlight, colors.primary), style = browseTitleStyle(16.sp, 21.sp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(searchMatchText(byline, highlight, colors.primary), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            details = {
                if (position != null) Text(searchMatchText(position.chapterPosition(),
                    highlight, colors.primary), style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (note != null) Text(note, color = if (error) colors.error else colors.primary,
                    style = MaterialTheme.typography.labelMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            },
            actions = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (action != null) MotionTextButton(action.onClick,
                        modifier = Modifier.weight(1f, fill = false).heightIn(min = 44.dp),
                        enabled = active && action.enabled, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(action.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (position != null) CompactSearchResumeButton(
                        position.chapterPosition(), book.title, active, null,
                    ) { onResume(position) }
                    more()
                }
            },
            hasContinuation = position != null, manyActions = position != null && action != null,
        )
    }
}
