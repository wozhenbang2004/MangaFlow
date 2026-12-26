package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.CompactSearchResumeButton
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.paneChange
import dev.mangaflow.ui.rememberReadingMatches
import dev.mangaflow.ui.searchMatchText

private enum class NovelShelfOrder(val label: String) {
    RECENT("最近阅读"), ADDED("最近加入"), TITLE("书名顺序"), UPDATED("有更新优先")
}

@Composable
internal fun NovelShelf(
    library: NovelLibraryState, positions: Map<NovelBookKey, NovelCheckpoint>,
    following: Map<NovelBookKey, NovelFollowResult>, localId: String, sourceLabel: (String) -> String,
    terms: List<String>, inset: Dp, backdrop: HazeState, active: Boolean,
    clear: () -> Unit, onImport: () -> Unit, canImport: Boolean, importRevision: Int?,
    onOpen: (NovelBook) -> Unit, onResume: (NovelCheckpoint) -> Unit,
    onRetryFollowing: (Map<NovelBookKey, NovelFollowResult>) -> Unit,
) {
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var sort by rememberSaveable { mutableStateOf(NovelShelfOrder.RECENT.name) }
    var list by rememberSaveable { mutableStateOf(false) }
    var sorting by remember(active) { mutableStateOf(false) }
    val order = NovelShelfOrder.valueOf(sort)
    val offline = remember(library.downloads) { library.downloads.groupingBy { it.book.key }.eachCount() }
    val context = LocalMangaContext.current
    val localKeys = remember(library.saved, localId) {
        library.saved.asSequence().filter { it.sourceId == localId }.map { it.key }.toSet()
    }
    var missing by remember(context) { mutableStateOf(emptySet<NovelBookKey>()) }
    LaunchedEffect(context, localKeys, importRevision) {
        if (importRevision == null) return@LaunchedEffect
        missing = if (localKeys.isEmpty()) emptySet() else novelResult {
            LocalNovelSource(context).missingCopies(localKeys)
        }.getOrDefault(localKeys)
    }
    val highlight = remember(terms) { terms.joinToString(" ") }
    val matches = rememberReadingMatches(library.saved, terms, positions, keepPrevious = false) {
        it.searchFields(sourceLabel(it.sourceId), positions[it.key]?.chapter)
    }
    // Per-book checks publish several intermediate states. Only a change to the
    // relevant membership set should move a tile or re-sort a large collection.
    val owners = remember(library.saved) { library.saved.associateBy { it.key } }
    val checks = remember(following, owners, library.following) {
        following.filter { (key, result) -> key in library.following && owners[key] === result.observed }
    }
    val updated = remember(checks) { checks.filterValues { it.updated }.keys }
    val failed = remember(checks) { checks.filterValues { it.problem != null && !it.checking } }
    val filters = remember { listOf("全部", "续读", "追更", "离线", "本地", "有更新", "检查失败") }
    val counts = remember(matches, positions, library.following, offline, updated, failed.keys, localId, missing) {
        matches?.let { books ->
            var reading = 0
            var tracked = 0
            var available = 0
            var local = 0
            var updates = 0
            var failures = 0
            for (book in books) {
                val key = book.key
                if (key in positions) reading++
                if (book.sourceId != localId && key in library.following) {
                    tracked++
                    if (key in updated) updates++
                    if (key in failed) failures++
                }
                if (book.sourceId == localId) local++
                if ((book.sourceId == localId && key !in missing) || key in offline) available++
            }
            listOf(books.size, reading, tracked, available, local, updates, failures)
        }
    }
    val visible = remember(matches, filter, order, positions.takeIf { filter == 1 || order == NovelShelfOrder.RECENT },
        library.following.takeIf { filter == 2 }, offline.takeIf { filter == 3 }, missing.takeIf { filter == 3 }, localId,
        updated.takeIf { filter == 5 || order == NovelShelfOrder.UPDATED }, failed.keys.takeIf { filter == 6 }) {
        val books = if (filter == 0) matches.orEmpty() else matches.orEmpty().filter { book ->
            when (filter) {
                1 -> book.key in positions
                2 -> book.sourceId != localId && book.key in library.following
                3 -> (book.sourceId == localId && book.key !in missing) || book.key in offline
                4 -> book.sourceId == localId
                5 -> book.key in updated
                6 -> book.key in failed
                else -> true
            }
        }
        when (order) {
            NovelShelfOrder.RECENT -> books.sortedByDescending { positions[it.key]?.updatedAt ?: Long.MIN_VALUE }
            NovelShelfOrder.ADDED -> books
            NovelShelfOrder.TITLE -> books.sortedWith { a, b -> a.title.compareTo(b.title, ignoreCase = true) }
            NovelShelfOrder.UPDATED -> books.sortedByDescending { it.key in updated }
        }
    }
    if (library.saved.isEmpty()) {
        EmptyMessage("书架还没有轻小说", "从发现页收藏作品，也可以一次导入多本 EPUB 或 TXT。",
            "导入小说".takeIf { canImport }, onImport)
        return
    }
    Column(Modifier.fillMaxSize()) {
        val showFailed = filter == 6 || library.following.any { it.sourceId != localId }
        NovelCollectionBar(if (showFailed) filters else filters.dropLast(1), filter, { filter = it }, inset, counts, active) {
            if (filter == 6) {
                val targets = remember(visible, failed) {
                    visible.mapNotNull { book -> failed[book.key]?.let { book.key to it } }.toMap()
                }
                MotionTextButton({ onRetryFollowing(targets) }, modifier = Modifier.heightIn(min = 44.dp),
                    enabled = active && targets.isNotEmpty(), contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(if (targets.isEmpty()) "重试失败项" else "重试 ${targets.size} 部", maxLines = 1)
                }
            }
            val label = if (list) "切换到封面墙" else "切换到图文列表"
            MotionIconButton({ list = !list }, Modifier.size(44.dp), enabled = active, tooltip = label) {
                Icon(if (list) Icons.Outlined.GridView else Icons.Outlined.ViewList, label, Modifier.size(20.dp))
            }
            Box {
                val description = "书架排序，当前${order.label}"
                MotionIconButton({ sorting = !sorting }, Modifier.size(44.dp), enabled = active, tooltip = description) {
                    Icon(Icons.AutoMirrored.Outlined.Sort, description, Modifier.size(20.dp))
                }
                AnchoredActionMenu(sorting && active, NovelShelfOrder.entries.map { option ->
                    ActionMenuEntry(option.label, selected = option == order) { sort = option.name }
                }, onDismiss = { sorting = false }, backdrop = backdrop)
            }
        }
        val positionsByFilter = key(order) { List(filters.size) { rememberLazyGridState() } }
        val grid = if (terms.isEmpty()) positionsByFilter[filter]
            else key(filter, order, terms) { rememberLazyGridState() }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            when {
                matches == null -> QuietLoading("正在查找书架")
                visible.isEmpty() && matches.isEmpty() -> NovelNoMatches(clear)
                visible.isEmpty() -> EmptyMessage(when (filter) {
                    1 -> "暂无可续读的作品"
                    2 -> "暂无追更作品"
                    4 -> if (terms.isEmpty()) "暂无本地小说" else "本地小说中没有匹配项"
                    5 -> "暂无已检测到更新的作品"
                    6 -> "当前没有检查失败的作品"
                    else -> "暂无离线作品"
                }, when (filter) {
                    1 -> "阅读后可从这里回到上次的位置。"
                    2 -> "在作品详情里开启追更。"
                    4 -> "可多选 EPUB 或 TXT。移出书架的副本可在下载页重新加入。"
                    5 -> "在作品详情里开启追更后，点击书架上方的刷新按钮检查更新。"
                    6 -> "重试中的作品可在追更里查看。"
                    else -> "导入本地文件，或在目录中下载章节。"
                }, when {
                    filter == 6 -> "查看追更"
                    filter == 4 && terms.isEmpty() && canImport -> "导入小说"
                    else -> "查看全部"
                }) {
                    when {
                        filter == 6 -> filter = 2
                        filter == 4 && terms.isEmpty() && canImport -> onImport()
                        else -> filter = 0
                    }
                }
                else -> {
                    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val room = maxWidth - inset * 2
                    val gap = if (room >= 740.dp) 18.dp else 10.dp
                    val columns = if (list) {
                        if (room >= 860.dp * scale) 2 else 1
                    } else MangaLayout.columns(maxWidth, 8,
                        (if (room >= 640.dp) 146.dp else 90.dp) * scale, gap, inset)
                    val compact = room < 480.dp * scale
                    val wide = room >= 600.dp
                    LazyVerticalGrid(GridCells.Fixed(columns), modifier = Modifier.fillMaxSize().paneChange(filter),
                        state = grid, contentPadding = PaddingValues(horizontal = inset, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalArrangement = Arrangement.spacedBy(if (list) 6.dp else 18.dp)) {
                        items(visible, key = { it.key.homeResumeKey() }, contentType = { list }) { book ->
                            val position = positions[book.key]
                            val followed = book.key in library.following
                            val check = checks[book.key]
                            val count = offline[book.key] ?: 0
                            val note = when {
                                check?.checking == true -> "检查更新中"
                                check?.problem != null -> check.problem
                                check?.updated == true -> book.latest.takeIf(String::isNotBlank)?.let { "有更新 · $it" } ?: "有更新"
                                book.key in missing -> "需重新选择原件"
                                book.sourceId == localId -> "本地导入"
                                count > 0 -> if (followed) "追更 · 已存 $count 章" else "已存 $count 章"
                                followed -> "追更中"
                                else -> null
                            }
                            val byline = listOf(book.author, sourceLabel(book.sourceId))
                                .filter(String::isNotBlank).joinToString(" · ")
                            val error = book.key in missing || check?.checking != true && check?.problem != null
                            if (list) NovelShelfLine(book, byline, highlight, note, error, position, compact, onOpen, onResume)
                            else NovelShelfCover(book, byline, highlight, note, error, position, wide, onOpen, onResume)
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
private fun NovelShelfCover(
    book: NovelBook, byline: String, highlight: String, note: String?, error: Boolean, position: NovelCheckpoint?,
    wide: Boolean, onOpen: (NovelBook) -> Unit, onResume: (NovelCheckpoint) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(Modifier.fillMaxWidth().novelAction("打开作品目录") { onOpen(book) },
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NovelCover(book, Modifier.fillMaxWidth().aspectRatio(2f / 3f).mangaCoverCard(10.dp, 6.dp))
            Text(searchMatchText(book.title, highlight, colors.primary), Modifier.padding(top = 4.dp), style = if (wide) browseTitleStyle(16.sp, 22.sp)
                else browseTitleStyle(14.sp, 19.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(searchMatchText(byline, highlight, colors.primary), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, style = MaterialTheme.typography.labelMedium,
                color = if (error) colors.error else colors.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (position != null) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
            .novelAction("继续阅读，" + novelChapterLocation(position.chapter, position.blockIndex)) { onResume(position) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(Icons.Outlined.AutoStories, "续读", Modifier.size(16.dp), tint = colors.primary)
            Text(position.chapter.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = colors.primary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun NovelShelfLine(
    book: NovelBook, byline: String, highlight: String, note: String?, error: Boolean, position: NovelCheckpoint?,
    compact: Boolean, onOpen: (NovelBook) -> Unit, onResume: (NovelCheckpoint) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val cover = if (compact) 68.dp else 84.dp
    Row(Modifier.fillMaxWidth().novelAction("打开作品目录") { onOpen(book) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        NovelCover(book, Modifier.size(cover, cover * 1.5f).mangaCoverCard(9.dp, 5.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(searchMatchText(book.title, highlight, colors.primary), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(searchMatchText(byline, highlight, colors.primary), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (position != null) Text(searchMatchText(novelChapterLocation(position.chapter, position.blockIndex), highlight, colors.primary),
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, color = if (error) colors.error else colors.primary,
                style = MaterialTheme.typography.labelMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (compact && position != null) CompactSearchResumeButton(
                novelChapterLocation(position.chapter, position.blockIndex), book.title, true, null) { onResume(position) }
        }
        if (!compact && position != null) CompactSearchResumeButton(
            novelChapterLocation(position.chapter, position.blockIndex), book.title, true, null) { onResume(position) }
    }
}
