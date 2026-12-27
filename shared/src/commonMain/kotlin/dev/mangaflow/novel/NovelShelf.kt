package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import dev.mangaflow.ui.CatalogueState
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.paneChange
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.tryAttachedFocus
import dev.mangaflow.ui.rememberReadingMatches
import dev.mangaflow.ui.searchMatchText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** Only immutable captures may enter the worker. A changed visit or filter
 * cancels its predecessor instead of publishing results for a stale scope. */
@Composable
internal fun <T : Any> rememberNovelProjection(
    size: Int, vararg keys: Any?, calculate: (CoroutineContext?) -> T,
): T? {
    val result = remember(*keys) { mutableStateOf(if (size <= 256) calculate(null) else null) }
    if (result.value == null) LaunchedEffect(result) {
        result.value = withContext(Dispatchers.Default) { calculate(coroutineContext) }
    }
    return result.value
}

private enum class ShelfSection(val label: String) {
    ALL("全部"), READING("续读"), WAITING("待开始"), FOLLOWED("追更"), UPDATED("有更新"),
    BOOKMARKS("有书签"), OFFLINE("离线"), LOCAL("本地"), FAILED("检查失败"),
}

private enum class NovelShelfOrder(val label: String) {
    RECENT("最近阅读"), ADDED("最近加入"), TITLE("书名顺序"), UPDATED("有更新优先")
}

/** Follow responses can move books between filters. Freeze the exact visible
 * editions and keep only exceptions to a select-all operation while picking. */
internal class NovelShelfBatch(
    val books: List<NovelBook>, private val following: Set<NovelBookKey>, private val epoch: Long,
) {
    var review by mutableStateOf<NovelShelfRemoval?>(null)
    var preparing by mutableStateOf(false)
    private var all by mutableStateOf(false)
    private val changed = mutableStateMapOf<NovelBookKey, Unit>()
    val count get() = if (all) books.size - changed.size else changed.size

    fun contains(key: NovelBookKey) = (key in changed) != all
    fun toggle(key: NovelBookKey) {
        if (key in changed) changed.remove(key) else changed[key] = Unit
    }

    fun selectAll(value: Boolean) {
        all = value
        changed.clear()
    }

    suspend fun prepareReview() {
        val base = all
        val exceptions = changed.toMap()
        val removal = withContext(Dispatchers.Default) {
            val picked = ArrayList<NovelBook>()
            val stop = mutableSetOf<NovelBookKey>()
            for ((index, book) in books.withIndex()) {
                if (index % 256 == 0) coroutineContext.ensureActive()
                val key = book.key
                if ((key in exceptions) != base) {
                    picked.add(book)
                    if (key in following) stop.add(key)
                }
            }
            NovelShelfRemoval(picked, stop, epoch)
        }
        if (all == base && changed.toMap() == exceptions && removal.books.isNotEmpty()) review = removal
    }
}

@Composable
private fun ShelfBatchBar(batch: NovelShelfBatch, inset: Dp, active: Boolean, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val keyboard = rememberKeyboardNavigation()
    val exit = remember { FocusRequester() }
    LaunchedEffect(batch) {
        withFrameNanos { }
        if (active && keyboard()) exit.tryAttachedFocus()
    }
    val count = batch.count
    val total = batch.books.size
    val canChange = active && !batch.preparing && batch.review == null
    val review: () -> Unit = {
        if (canChange && count > 0 && !batch.preparing) {
            batch.preparing = true
            scope.launch {
                try { batch.prepareReview() } finally { batch.preparing = false }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = inset)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val text = maxWidth >= 348.dp * scale
        val full = count == total
        val select = if (full) "取消全选" else "全选这 $total 本"
        val remove = if (count == 0) "移出书架" else "移出 $count 本"
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            MotionIconButton(onClose, Modifier.size(44.dp).focusRequester(exit), enabled = active, tooltip = "退出管理") {
                Icon(Icons.Outlined.Close, "退出管理", Modifier.size(20.dp))
            }
            Text(if (text) "已选 $count / $total 本" else "$count / $total",
                Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (text) {
                MotionTextButton({ batch.selectAll(!full) }, enabled = canChange, contentPadding = PaddingValues(8.dp)) {
                    Text(if (full) "取消全选" else "全选", maxLines = 1)
                }
                MotionTextButton(review, enabled = canChange && count > 0, contentPadding = PaddingValues(8.dp)) {
                    Text("移出书架", maxLines = 1)
                }
            } else {
                MotionIconButton({ batch.selectAll(!full) }, Modifier.size(44.dp), enabled = canChange, tooltip = select) {
                    Icon(if (full) Icons.Outlined.CheckBox else Icons.Outlined.SelectAll, select, Modifier.size(20.dp))
                }
                MotionIconButton(review, Modifier.size(44.dp), enabled = canChange && count > 0, tooltip = remove) {
                    Icon(Icons.Outlined.RemoveCircleOutline, remove, Modifier.size(20.dp))
                }
            }
        }
    }
}

/** One snapshot for catalogue membership, local copy checks and the shelf's
 * exact follow owners. It survives a book visit, never a library restore. */
internal class NovelShelfIndex(
    val owners: Map<NovelBookKey, NovelBook>, val local: Set<NovelBookKey>,
)

@Composable
internal fun rememberNovelShelfIndex(library: NovelLibraryState, localId: String): NovelShelfIndex? {
    val books = library.saved
    return rememberNovelProjection(books.size, books, localId, library.restoreEpoch) { worker ->
        val local = mutableSetOf<NovelBookKey>()
        val owners = buildMap<NovelBookKey, NovelBook>(books.size) {
            for ((index, book) in books.withIndex()) {
                if (index % 128 == 0) worker?.ensureActive()
                val key = book.key
                put(key, book)
                if (key.sourceId == localId) local.add(key)
            }
        }
        NovelShelfIndex(owners, local)
    }
}

private class ShelfFacts(
    val offline: Map<NovelBookKey, Int>, val bookmarked: Map<NovelBookKey, Int>, val read: Set<NovelBookKey>,
)

private fun shelfFacts(library: NovelLibraryState, shelf: NovelShelfIndex, worker: CoroutineContext?): ShelfFacts {
    // Older records can share a public id with a different current edition.
    // Check membership against the same indexed owner used by the shelf card.
    val owners = shelf.owners
    var visited = 0
    fun belongs(book: NovelBook): Boolean {
        if (visited++ % 128 == 0) worker?.ensureActive()
        return owners[book.key]?.sameReadingEdition(book) == true
    }
    val offline = library.downloads.asSequence().filter { belongs(it.book) }.groupingBy { it.book.key }.eachCount()
    val bookmarked = library.bookmarks.asSequence().filter { belongs(it.book) }.groupingBy { it.book.key }.eachCount()
    val read = buildSet {
        library.progress.forEach { if (belongs(it.book)) add(it.book.key) }
        library.chapterProgress.forEach { if (belongs(it.book)) add(it.book.key) }
    }
    return ShelfFacts(offline, bookmarked, read)
}

/** Old libraries can have thousands of chapter records for just a handful of books.
 * The default wall can show books and their latest positions before these counts are ready. */
@Composable
private fun rememberShelfFacts(library: NovelLibraryState, shelf: NovelShelfIndex): ShelfFacts? {
    val size = library.progress.size + library.chapterProgress.size + library.downloads.size + library.bookmarks.size
    return rememberNovelProjection(size, shelf, library.progress, library.chapterProgress, library.downloads, library.bookmarks) {
        shelfFacts(library, shelf, it)
    }
}

@Composable
internal fun NovelShelf(
    library: NovelLibraryState, shelf: NovelShelfIndex, positions: Map<NovelBookKey, NovelCheckpoint>,
    following: Map<NovelBookKey, NovelFollowResult>, localId: String,
    batch: NovelShelfBatch?, onBatch: (NovelShelfBatch?) -> Unit, sourceLabel: (String) -> String,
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
    val facts = rememberShelfFacts(library, shelf)
    val volumes = rememberNovelVolumeLabels(library.downloads)
    val offline = facts?.offline.orEmpty()
    val read = facts?.read.orEmpty()
    val bookmarked = facts?.bookmarked.orEmpty()
    val context = LocalMangaContext.current
    val localKeys = shelf.local
    var checkedLocal by remember(context, localKeys, importRevision) { mutableStateOf<Set<NovelBookKey>?>(null) }
    val checkingLocal = localKeys.isNotEmpty() && checkedLocal == null
    val missing = checkedLocal.orEmpty()
    LaunchedEffect(context, localKeys, importRevision) {
        if (importRevision == null) return@LaunchedEffect
        checkedLocal = if (localKeys.isEmpty()) emptySet() else novelResult {
            LocalNovelSource(context).missingCopies(localKeys)
        }.getOrDefault(localKeys)
    }
    fun positionFor(book: NovelBook) = positions[book.key]?.takeIf(book::acceptsEditionPosition)
    val highlight = remember(terms) { terms.joinToString(" ") }
    val matches = if (terms.isNotEmpty() && volumes == null) null else
        rememberReadingMatches(library.saved, terms, positions, volumes, keepPrevious = false) {
            val point = positionFor(it)
            val title = point?.let { cursor -> volumes?.title(cursor) }
            it.searchFields(sourceLabel(it.sourceId), point?.chapter) + if (title == null) "" else "\n$title"
        }
    // Per-book checks publish several intermediate states. Only a change to the
    // relevant membership set should move a tile or re-sort a large collection.
    val owners = shelf.owners
    val checks = remember(following, owners, library.following, library.restoreEpoch) {
        following.filter { (key, result) -> key in library.following && owners[key] === result.observed }
    }
    val updated = remember(checks) { checks.filterValues { it.updated }.keys }
    val failed = remember(checks) { checks.filterValues { it.problem != null && !it.checking } }
    val retryCutoff = rememberNovelRetryCutoff(failed) { cutoff ->
        failed.values.asSequence().mapNotNull { it.retryAt }.filter { it > cutoff }.minOrNull()
    }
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
            ShelfSection.READING -> owners[key]?.let { positionFor(it) } != null && key !in missing &&
                !(checkingLocal && key.sourceId == localId)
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
        val countsBySection = rememberNovelProjection(matches.size, matches, positions, read, bookmarked.keys,
            library.following, offline.keys, localId, missing, sections) { worker ->
            val fixed = sections.filter { it != ShelfSection.UPDATED && it != ShelfSection.FAILED }
            val result = IntArray(ShelfSection.entries.size)
            val subset = if (matches === library.saved) null else mutableSetOf<NovelBookKey>()
            for ((index, book) in matches.withIndex()) {
                if (index % 128 == 0) worker?.ensureActive()
                val key = book.key
                subset?.add(key)
                for (section in fixed) if (includes(key, section)) result[section.ordinal]++
            }
            result to (subset ?: owners.keys)
        }
        if (countsBySection == null) null else remember(countsBySection, updated, failed.keys) {
            val (totals, matched) = countsBySection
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
    val books = matches.orEmpty()
    val natural = order == NovelShelfOrder.ADDED || order == NovelShelfOrder.RECENT && positions.isEmpty()
    val sorted = if (natural) books else rememberNovelProjection(books.size, books, order,
        positions.takeIf { order == NovelShelfOrder.RECENT }, updated.takeIf { order == NovelShelfOrder.UPDATED }) { worker ->
        var operations = 0
        fun checkpoint() {
            if (operations++ % 256 == 0) worker?.ensureActive()
        }
        when (order) {
            NovelShelfOrder.RECENT -> {
                val recent = mutableListOf<Pair<NovelBook, Long>>()
                val remaining = mutableListOf<NovelBook>()
                for (book in books) {
                    checkpoint()
                    val point = positionFor(book)
                    if (point != null) recent.add(book to point.updatedAt) else remaining.add(book)
                }
                recent.sortWith { a, b ->
                    checkpoint()
                    b.second.compareTo(a.second)
                }
                buildList(books.size) {
                    recent.forEach { add(it.first) }
                    addAll(remaining)
                }
            }
            NovelShelfOrder.ADDED -> books
            NovelShelfOrder.TITLE -> books.sortedWith { a, b ->
                checkpoint()
                a.title.compareTo(b.title, ignoreCase = true)
            }
            NovelShelfOrder.UPDATED -> if (updated.isEmpty()) books else {
                val (fresh, remaining) = books.partition {
                    checkpoint()
                    it.key in updated
                }
                fresh + remaining
            }
        }
    }
    // Individual follow replies can reorder the same collection in quick
    // succession. Leave its grid in place while the new order is computed.
    // Changes to membership, search or restore never reuse that prior order.
    val ordered = if (order != NovelShelfOrder.UPDATED || books.size <= 256) sorted else {
        var previous by remember(books, terms, library.restoreEpoch) {
            mutableStateOf<List<NovelBook>?>(null, referentialEqualityPolicy())
        }
        if (sorted != null) SideEffect { previous = sorted }
        sorted ?: previous
    }
    val selected = if (ordered == null || filter == ShelfSection.ALL) ordered else
        rememberNovelProjection(ordered.size, ordered, filter, positions.takeIf { filter == ShelfSection.READING },
        read.takeIf { filter == ShelfSection.WAITING }, bookmarked.keys.takeIf { filter == ShelfSection.BOOKMARKS },
        library.following.takeIf { filter == ShelfSection.FOLLOWED }, offline.keys.takeIf { filter == ShelfSection.OFFLINE },
        missing.takeIf { filter == ShelfSection.READING || filter == ShelfSection.WAITING || filter == ShelfSection.OFFLINE },
        localId, checkingLocal && (filter == ShelfSection.OFFLINE || filter == ShelfSection.READING || filter == ShelfSection.WAITING),
        updated.takeIf { filter == ShelfSection.UPDATED }, failed.keys.takeIf { filter == ShelfSection.FAILED }) { worker ->
        ordered.filterIndexed { i, book ->
            if (i % 128 == 0) worker?.ensureActive()
            includes(book.key, filter)
        }
    }
    val visible = batch?.books ?: selected.orEmpty()
    val awaitingFacts = facts == null && (filter == ShelfSection.OFFLINE || filter == ShelfSection.BOOKMARKS ||
        filter == ShelfSection.WAITING)
    val pending = matches == null || selected == null || awaitingFacts
    NovelShelfViewport(inset, list) { layout ->
        val targets = if (filter != ShelfSection.FAILED) emptyMap() else remember(visible, failed, retryCutoff) {
            visible.mapNotNull { book ->
                failed[book.key]?.takeIf { it.retryAt == null || it.retryAt <= retryCutoff }?.let { book.key to it }
            }.toMap()
        }
        val manage: (NovelBook?) -> Unit = { initial ->
            if (active && !pending && batch == null && visible.isNotEmpty()) {
                val selection = NovelShelfBatch(visible, library.following, library.restoreEpoch)
                if (initial != null) selection.toggle(initial.key)
                onBatch(selection)
            }
        }
        if (batch != null) ShelfBatchBar(batch, inset, active) { onBatch(null) }
        else NovelShelfControls(sections, filter, counts, order, list, active, backdrop, inset,
            onFilter = { filterName = it.name }, onOrder = { sort = it.name }, onLayout = { list = !list },
            retries = targets.size, onRetry = { onRetryFollowing(targets) }, wallFits = layout.wallFits,
            onManage = { manage(null) }, canManage = !pending && visible.isNotEmpty())
        val showFollow = filter == ShelfSection.FOLLOWED || filter == ShelfSection.UPDATED || filter == ShelfSection.FAILED
        if (batch == null && !layout.short && (showFollow && library.following.isNotEmpty() || failed.isNotEmpty())) {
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
        val anchor = rememberSaveable(grid, library.restoreEpoch, saver = Saver<NovelReturnTarget, String>(
            save = { it.key.orEmpty() }, restore = { NovelReturnTarget(it.takeIf(String::isNotEmpty)) },
        )) { NovelReturnTarget() }
        val focus = rememberNovelReturnFocus(anchor, active && batch == null, !pending) { target ->
            if (grid.layoutInfo.visibleItemsInfo.none { it.key == target }) {
                val index = withContext(Dispatchers.Default) { visible.indexOfFirst { it.collectionRowKey() == target } }
                if (index >= 0) grid.scrollToItem(index)
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            when {
                batch == null && matches == null -> QuietLoading("正在查找书架")
                batch == null && pending -> QuietLoading("正在整理书架记录")
                visible.isEmpty() && matches.isNullOrEmpty() -> NovelNoMatches(clear)
                visible.isEmpty() && checkingLocal && (filter == ShelfSection.OFFLINE || filter == ShelfSection.READING ||
                    filter == ShelfSection.WAITING) -> QuietLoading("正在核对本机副本")
                visible.isEmpty() -> NovelCollectionEmpty(when (filter) {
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
                    val first = visible.first().key
                    val spotlight = batch == null && layout.wallFits && terms.isEmpty() && order == NovelShelfOrder.RECENT &&
                        (filter == ShelfSection.ALL || filter == ShelfSection.READING) &&
                        positionFor(visible.first()) != null && first !in missing && first !in failed && first !in updated &&
                        !(checkingLocal && first.sourceId == localId)
                    LazyVerticalGrid(GridCells.Fixed(layout.columns), modifier = Modifier.fillMaxSize().paneChange(filter),
                        state = grid, contentPadding = PaddingValues(horizontal = inset, vertical = if (layout.short) 4.dp else 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(layout.gap),
                        verticalArrangement = Arrangement.spacedBy(if (layout.rows) 5.dp else 18.dp)) {
                        itemsIndexed(visible, key = { _, book -> book.collectionRowKey() },
                            span = if (spotlight) ({ i, _ -> GridItemSpan(if (i == 0) maxLineSpan else 1) }) else null,
                            contentType = { i, _ -> if (spotlight && i == 0) "resume" else if (layout.rows) "list" else "wall" }) { index, book ->
                            val key = book.key
                            val loadCover = active && covers.includes(index)
                            val unavailable = key in missing
                            val verifying = checkingLocal && key.sourceId == localId
                            val position = positionFor(book)?.takeUnless { unavailable || verifying }
                            val volume = position?.let { volumes?.title(it) }
                            val returnKey = book.collectionRowKey()
                            val entryModifier = focus.modifier(returnKey)
                            val open = {
                                focus.launch(returnKey)
                                onOpen(book)
                            }
                            val resume: (NovelCheckpoint) -> Unit = {
                                focus.launch(returnKey)
                                onResume(it)
                            }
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
                                    open, resume, modifier = entryModifier, status = note, loadCover = loadCover, volume = volume)
                                return@itemsIndexed
                            }
                            val byline = listOf(sourceLabel(book.sourceId), book.author).distinct()
                                .filter(String::isNotBlank).joinToString(" · ")
                            val failure = failed[key]
                            val error = unavailable || failure != null
                            val action = when {
                                unavailable && onRepairLocal != null ->
                                    ActionMenuEntry("重选原件", icon = Icons.Outlined.FileOpen) { onRepairLocal(book.id) }
                                failure?.retryAt != null && failure.retryAt > retryCutoff ->
                                    ActionMenuEntry("等待来源", enabled = false) {}
                                failure != null -> ActionMenuEntry("重试追更", icon = Icons.Outlined.Refresh) {
                                    onRetryFollowing(mapOf(key to failure))
                                }
                                else -> null
                            }
                            NovelShelfEntry(book, byline, highlight, note, error, check?.updated == true,
                                position, volume, layout, active, action,
                                open, resume, { manage(book) }, loadCover, batch, entryModifier)
                        }
                    }
                }
            }
        }
    }
}

private class ShelfGeometry(width: Dp, height: Dp, inset: Dp, scale: Float, list: Boolean) {
    private val room: Dp = width - inset * 2
    val gap: Dp = if (room >= 740.dp) 18.dp else 12.dp
    val short: Boolean = height < 328.dp * scale
    private val wallColumns: Int = MangaLayout.columns(width, 8,
        (if (room >= 640.dp) 154.dp else 124.dp) * scale, gap, inset)
    val wallFits: Boolean = wallColumns > 1 && !short
    val rows: Boolean = list || !wallFits
    val columns: Int = if (rows) MangaLayout.columns(width, 3, 414.dp * scale, gap, inset) else wallColumns
    private val lane: Dp = (room - gap * (columns - 1)) / columns
    val spacious: Boolean = lane >= 390.dp * scale
    val narrow: Boolean = lane < 226.dp * scale
}

@Composable
private fun NovelShelfViewport(inset: Dp, list: Boolean, content: @Composable ColumnScope.(ShelfGeometry) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val layout = remember(maxWidth, maxHeight, inset, scale, list) {
            ShelfGeometry(maxWidth, maxHeight, inset, scale, list)
        }
        Column(Modifier.fillMaxSize()) { content(layout) }
    }
}

@Composable
private fun NovelShelfControls(
    sections: List<ShelfSection>, selected: ShelfSection, counts: List<Int>?, order: NovelShelfOrder, list: Boolean,
    active: Boolean, backdrop: HazeState, inset: Dp, onFilter: (ShelfSection) -> Unit, onOrder: (NovelShelfOrder) -> Unit,
    onLayout: () -> Unit, retries: Int, onRetry: () -> Unit, wallFits: Boolean,
    onManage: () -> Unit, canManage: Boolean,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = inset)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val retry = "重试 $retries 本检查失败的作品".takeIf { retries > 0 }
        // A retry can complete while the pointer is over this row. The active
        // section owns its slot, not the current number of failures.
        val retryButton = selected == ShelfSection.FAILED && maxWidth >= 88.dp + 112.dp * scale
        val layoutButton = wallFits && maxWidth >= 360.dp * scale + if (retryButton) 44.dp else 0.dp
        val manageButton = maxWidth >= 520.dp * scale
        val orderLabel = maxWidth >= 820.dp * scale
        val labels = remember(sections) { sections.map { it.label } }
        var sorting by remember(active, layoutButton, retryButton, manageButton, wallFits) { mutableStateOf(false) }
        val layoutLabel = if (list) "切换到封面墙" else "切换到图文列表"
        val layoutIcon = if (list) Icons.Outlined.GridView else Icons.Outlined.ViewList
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // One measured prefix and one overflow menu. A rare filter never
            // replaces a different quick tab under the pointer.
            CollectionTabs(labels, sections.indexOf(selected), { onFilter(sections[it]) }, Modifier.weight(1f),
                counts = counts, unit = "本", enabled = active && !sorting)
            if (retryButton) {
                val label = retry ?: "当前没有可重试的作品"
                MotionIconButton(onRetry, Modifier.size(44.dp), enabled = active && retry != null, tooltip = label) {
                    Icon(Icons.Outlined.Refresh, label, Modifier.size(19.dp),
                        tint = if (retry != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline)
                }
            }
            if (layoutButton) MotionIconButton(onLayout, Modifier.size(44.dp), enabled = active, tooltip = layoutLabel) {
                Icon(layoutIcon, layoutLabel, Modifier.size(20.dp))
            }
            if (manageButton) MotionIconButton(onManage, Modifier.size(44.dp), enabled = active && canManage, tooltip = "管理书架") {
                Icon(Icons.Outlined.Checklist, "管理书架", Modifier.size(20.dp))
            }
            val trigger = remember { FocusRequester() }
            Box(Modifier.focusRequester(trigger)) {
                val description = if (manageButton) "书架排序 · ${order.label}" else "排序与管理书架 · ${order.label}"
                if (orderLabel) MotionTextButton({ sorting = true }, enabled = active,
                    modifier = Modifier.width(40.dp + 74.dp * scale).heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Sort, null, Modifier.size(18.dp))
                    Text(order.label, Modifier.padding(start = 6.dp), maxLines = 1)
                } else MotionIconButton({ sorting = true }, Modifier.size(44.dp), enabled = active,
                    tooltip = description) {
                    Icon(Icons.AutoMirrored.Outlined.Sort, description, Modifier.size(20.dp))
                }
                NovelActionMenu(trigger, sorting, active, if (sorting) buildList {
                    for (option in NovelShelfOrder.entries) {
                        add(ActionMenuEntry(option.label, selected = option == order) { onOrder(option) })
                    }
                    if (wallFits && !layoutButton) add(ActionMenuEntry(layoutLabel, icon = layoutIcon, onClick = onLayout))
                    if (!manageButton) add(ActionMenuEntry("管理书架", enabled = canManage,
                        icon = Icons.Outlined.Checklist, onClick = onManage))
                    if (retry != null && !retryButton)
                        add(ActionMenuEntry(retry, icon = Icons.Outlined.Refresh, onClick = onRetry))
                } else emptyList(), onDismiss = { sorting = false }, backdrop = backdrop)
            }
        }
    }
}

/** Title and jacket always go to the directory. The position owns its own
 * target, independent of a failed update check or a pending new chapter. */
@Composable
private fun NovelShelfEntry(
    book: NovelBook, byline: String, highlight: String, note: String?, error: Boolean, updated: Boolean,
    point: NovelCheckpoint?, volume: String?, layout: ShelfGeometry,
    active: Boolean, action: ActionMenuEntry?, onOpen: () -> Unit,
    onResume: (NovelCheckpoint) -> Unit, onManage: () -> Unit, loadCover: Boolean,
    batch: NovelShelfBatch?, modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val rows = layout.rows
    val spacious = layout.spacious
    val short = layout.short
    val narrow = layout.narrow
    val input = remember(book.key) { MutableInteractionSource() }
    var focused by remember(book.key) { mutableStateOf(false) }
    val hover = if (platformKind == PlatformKind.DESKTOP) input.collectIsHoveredAsState().value else false
    val picked = batch?.contains(book.key) == true
    val fill = when {
        picked -> colors.primaryContainer
        focused -> colors.primary.copy(alpha = .12f)
        hover -> colors.onSurface.copy(alpha = .06f)
        else -> Color.Transparent
    }
    val emphasis = if (picked) colors.onPrimaryContainer else colors.onSurface
    val muted = if (picked) colors.onPrimaryContainer else colors.onSurfaceVariant
    val ink = if (picked) colors.onPrimaryContainer else colors.primary
    val caption = point?.chapter?.withVolume(volume)
    val canResume = point != null && active && batch == null
    val status = note.takeUnless { batch != null && !error }
    val identity: @Composable () -> Unit = {
        Text(searchMatchText(book.title, highlight, ink), Modifier.fillMaxWidth(),
            style = if (spacious) browseTitleStyle(18.sp, 24.sp) else browseTitleStyle(16.sp, 22.sp),
            color = emphasis, minLines = if (rows) 1 else 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (byline.isNotBlank()) Text(searchMatchText(byline, highlight, ink), Modifier.padding(top = 2.dp),
            color = muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val position: @Composable () -> Unit = {
        if (point != null) {
            val direct = if (!canResume) Modifier else Modifier.novelAction(
                "继续阅读《${book.title}》，$caption，${point.paragraphPosition()}",
            ) { onResume(point) }
            Column(Modifier.fillMaxWidth().then(direct).heightIn(min = 44.dp).padding(vertical = 4.dp),
                verticalArrangement = Arrangement.Center) {
                if (!caption.isNullOrBlank()) Text(searchMatchText(caption, highlight, ink),
                    color = emphasis, style = MaterialTheme.typography.bodySmall,
                    maxLines = if (short && spacious) 1 else 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (batch == null) Icon(Icons.Outlined.AutoStories, null, Modifier.size(15.dp), tint = ink)
                    val prefix = if (batch == null) "续读 · " else ""
                    Text(prefix + point.paragraphPosition(), color = ink, style = MaterialTheme.typography.labelLarge,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    val detail: @Composable () -> Unit = {
        if (!status.isNullOrBlank()) {
            val tone = when {
                error && batch == null -> colors.error
                updated -> ink
                else -> muted
            }
            if (batch == null && action != null) {
                val retry = if (active && action.enabled) Modifier.novelAction(action.label, action.onClick) else Modifier
                Column(Modifier.fillMaxWidth().then(retry).heightIn(min = 44.dp).padding(vertical = 3.dp),
                    verticalArrangement = Arrangement.Center) {
                    Text(status, color = tone, style = MaterialTheme.typography.bodySmall,
                        maxLines = if (rows) 3 else 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        action.icon?.let { Icon(it, null, Modifier.size(15.dp), tint = tone) }
                        Text(action.label, color = if (action.enabled) tone else muted,
                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else Text(status, Modifier.padding(top = 3.dp), color = tone, style = MaterialTheme.typography.labelMedium,
                maxLines = if (error || updated) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
    }
    val body: @Composable (Modifier, @Composable () -> Unit) -> Unit = { target, tools ->
        if (rows) {
            val size = when {
                narrow -> 48.dp
                short -> 58.dp
                spacious -> 90.dp
                else -> 72.dp
            }
            Column(target.padding(vertical = if (short) 4.dp else 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (spacious) 14.dp else 9.dp)) {
                    Box {
                        NovelCover(book, Modifier.size(size, size * 1.5f).mangaCoverCard(9.dp, 5.dp),
                            miniature = narrow, canRetry = active && batch == null && !narrow, load = loadCover)
                        if (narrow) Box(Modifier.align(Alignment.TopEnd)) { tools() }
                    }
                    Column(Modifier.weight(1f)) {
                        identity()
                        if (!narrow) {
                            position()
                            detail()
                        }
                    }
                    if (!narrow) tools()
                }
                if (narrow) {
                    position()
                    detail()
                }
            }
        } else {
            Column(target) {
                Box(Modifier.fillMaxWidth()) {
                    NovelCover(book, Modifier.fillMaxWidth().aspectRatio(2f / 3f).mangaCoverCard(11.dp, 6.dp),
                        canRetry = active && batch == null, load = loadCover)
                    Box(Modifier.align(Alignment.TopEnd)) { tools() }
                }
                Spacer(Modifier.height(8.dp))
                identity()
                position()
                detail()
            }
        }
    }
    val base = modifier.fillMaxWidth().background(fill, RoundedCornerShape(12.dp))
        .onFocusChanged { focused = it.hasFocus }
    if (batch != null) {
        body(base.toggleable(value = picked, enabled = active && !batch.preparing, role = Role.Checkbox, interactionSource = input,
            indication = null, onValueChange = { if (batch.review == null) batch.toggle(book.key) })) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.background(colors.surface, RoundedCornerShape(8.dp)).padding(4.dp)) {
                    Icon(if (picked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, null,
                        Modifier.size(21.dp), tint = if (picked) colors.primary else colors.onSurfaceVariant)
                }
            }
        }
    } else {
        val select = ActionMenuEntry("管理书架 · 选中这本", icon = Icons.Outlined.Checklist, onClick = onManage)
        NovelBookCommands(book, active, !rows || narrow, onOpen, point, null, onResume, action, select,
            showButton = rows || error || focused || hover || platformKind != PlatformKind.DESKTOP) { manage, more ->
            body(base.novelWorkClick(input, active, "查看《${book.title}》目录", onOpen, manage), more)
        }
    }
}
