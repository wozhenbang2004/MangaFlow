package dev.mangaflow.ui

import dev.mangaflow.background.ApplicationOperations
import dev.mangaflow.background.ApplicationOperationPhase
import dev.mangaflow.background.UserOperationKeys
import dev.mangaflow.background.StorageCleanupResult
import dev.mangaflow.background.StorageCleanupFailure
import dev.mangaflow.background.clearStorageCache

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.MangaApplicationServices
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaDetail
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.storage.LocalDesktopStorageLocation
import dev.mangaflow.platform.storage.StorageLocationController
import dev.mangaflow.reader.ReaderDialogSurface
import dev.mangaflow.reader.panels.*
import dev.mangaflow.storage.*
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.rememberFolderPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private data class StorageClearPlan(val items: List<StoredCacheItem>, val legacy: Boolean, val legacyBytes: Long,
    val protectedCount: Int, val protectedBytes: Long, val estimatedBytes: Long, val label: String,
    val legacyRevision: Long?, val legacyStamp: String?, val excluded: Int)
private data class StoragePane(val area: CacheArea?, val book: String?, val source: String?, val review: StorageClearPlan?,
    val snapshot: StorageCacheSnapshot?, val items: List<StoredCacheItem>, val groups: List<StorageGroup>)

private class StorageGroup(val key: String, val value: List<StoredCacheItem>) {
    val bytes = value.sumOf { it.bytes }
    val held = value.filter { it.protected }.sumOf { it.bytes }
    val anime = value.any { it.isAnimeStorage() }
}

private fun List<StoredCacheItem>.bySize(key: (StoredCacheItem) -> String) =
    groupBy(key).map { (id, items) -> StorageGroup(id, items) }.sortedByDescending { it.bytes }

/** One retained panel; overview, drill-down and review share the same header and scroll owner. */
@Composable
internal fun StorageManagementDialog(visible: Boolean, backdrop: HazeState, library: LibraryStore,
    repository: dev.mangaflow.data.UnifiedMangaRepository?,
    active: Boolean = true,
    onDismiss: () -> Unit, onClosed: () -> Unit, onDownloads: () -> Unit, onModels: () -> Unit,
    onAnimeDownloads: (() -> Unit)? = null,
    onNovelDownloads: (() -> Unit)? = null,
    onGalStorage: (() -> Unit)? = null,
) {
    // Retain the exit transition but unsubscribe from high-frequency transfers once dismissed.
    var mounted by remember { mutableStateOf(visible) }
    if (!visible && !mounted) return
    if (visible && !mounted) SideEffect { mounted = true }
    val context = LocalMangaContext.current
    val location = LocalDesktopStorageLocation.current
    val store = remember(context) { StorageCacheStore.get(context) }
    val experience = remember(context) { ExperiencePolicyStore.get(context) }
    val scope = rememberCoroutineScope()
    val downloads = remember(context) { DownloadStore.get(context) }
    // Byte samples cannot change library titles or invalidate the size of a finished download.
    val queue = downloads.queue.collectAsStateWithLifecycle()
    val entries by remember(queue) { derivedStateOf(referentialEqualityPolicy()) { queue.value.directory } }
    val animeDownloads = remember(context) { MangaApplicationServices.get(context).animeDownloads }
    val animeQueue = animeDownloads.state.collectAsStateWithLifecycle()
    val animeLoading by remember(animeQueue) { derivedStateOf(structuralEqualityPolicy()) { animeQueue.value.loading } }
    val animeStatuses by remember(animeQueue) {
        derivedStateOf(structuralEqualityPolicy()) { animeQueue.value.entries.map { it.id to it.status } }
    }
    val animeSources by remember(animeQueue) {
        derivedStateOf(structuralEqualityPolicy()) {
            buildMap<String, String> {
                for (task in animeQueue.value.entries) if (task.sourceId !in this) put(task.sourceId, task.sourceName)
            }
        }
    }
    val statuses = remember(entries) { entries.map { it.id to it.status } }
    val models = remember(context) { PanelModelStore.get(context) }
    val runtimes = remember(context) { PanelRuntimeStore.get(context) }
    val modelStates by models.states.collectAsStateWithLifecycle()
    val runtimeStates by runtimes.states.collectAsStateWithLifecycle()
    val favorites by library.favorites.collectAsStateWithLifecycle()
    val history by library.history.collectAsStateWithLifecycle()
    val operations = remember(context) { ApplicationOperations.get(context) }
    val operationStates by operations.state.collectAsStateWithLifecycle()
    val clearOperation = remember(operationStates) { operations.find(UserOperationKeys.CACHE) }
    val colors = MaterialTheme.colorScheme
    var snapshot by remember { mutableStateOf<StorageCacheSnapshot?>(null) }
    var area by remember { mutableStateOf<CacheArea?>(null) }
    var book by remember { mutableStateOf<String?>(null) }
    var source by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(StorageSelection.Empty) }
    var search by remember(area) { mutableStateOf("") }
    var ageDays by remember(area) { mutableIntStateOf(0) }
    val showAge = area == CacheArea.READING || area == CacheArea.ARTWORK
    val cutoff = remember(ageDays, snapshot) { wallTimeMillis() - ageDays * 86_400_000L }
    val term = search.trim()
    val filtered = ageDays > 0 || term.isNotEmpty()
    val routes = remember { linkedMapOf<List<String?>, LazyListState>() }
    val catalogs = remember(context) { ReaderCatalogStore(context) }
    var catalogTitles by remember(catalogs) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var currentDetail by remember(catalogs) { mutableStateOf<MangaDetail?>(null) }
    var plan by remember { mutableStateOf<StorageClearPlan?>(null) }
    val busy = clearOperation?.active == true
    var loading by remember { mutableStateOf(false) }
    var clearingMemory by remember { mutableStateOf(false) }
    var notice by remember(store) { mutableStateOf<ManagementNotice?>(null) }
    var rejectedClearId by remember(store) { mutableStateOf<String?>(null) }
    var reviewedClear by remember(store) { mutableStateOf<Pair<String, String>?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val imageLoader = remember(context) { SingletonImageLoader.get(imagePlatformContext(context)) }
    val known = remember(favorites, history, entries) {
        (history.map { it.manga } + entries.map { it.manga } + favorites)
            .associateBy { it.id }
    }
    LaunchedEffect(visible, active, revision, clearOperation?.id, clearOperation?.phase) {
        if (!visible || !active || busy) return@LaunchedEffect
        loading = true
        try {
            val observed = store.snapshot()
            catalogTitles = catalogs.storageTitles(observed.items)
            snapshot = observed
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { notice = ManagementNotice("用量读取未完成，点按刷新重试", ManagementSignal.ATTENTION) }
        finally { loading = false }
    }
    LaunchedEffect(visible, active, book, snapshot, catalogs) {
        currentDetail = null
        val id = book ?: return@LaunchedEffect
        if (!visible || !active || id == UNCLASSIFIED || id.startsWith(ANIME_BOOK_PREFIX)) return@LaunchedEffect
        currentDetail = catalogs.inspect(id)
    }
    val readUsage = visible && active
    val offline = storageReading(readUsage, revision, downloads, statuses) { downloads.storageBytes() }
    val animeOffline = storageReading(readUsage && !animeLoading, revision, animeDownloads, animeStatuses) {
        animeDownloads.storageBytes()
    }
    val novelOffline = if (onNovelDownloads != null) storageReading(readUsage, revision, context) {
        dev.mangaflow.novel.novelOfflineBytes(context)
    } else null
    val galStorage = if (onGalStorage != null) storageReading(readUsage, revision, context) {
        dev.mangaflow.galgame.galManagedBytes(context)
    } else null
    val owned = listOfNotNull(offline, animeOffline, novelOffline, galStorage)
    val independentBytes = owned.sumOf { it.bytes ?: 0L } + modelStates.values.sumOf { it.bytes } +
        runtimeStates.values.sumOf { it.bytes }
    fun back() {
        when {
            plan != null -> plan = null
            source != null -> { source = null }
            book != null -> { book = null }
            filtered -> { search = ""; ageDays = 0 }
            area != null -> { area = null; selected = StorageSelection.Empty }
            else -> onDismiss()
        }
    }
    val areaItems = remember(snapshot, area, ageDays, cutoff) {
        val all = snapshot?.items.orEmpty()
        if (area == null) all else all.filter { item ->
            item.resource.area == area && (!showAge || ageDays == 0 ||
                (item.resource.accessedAt.takeIf { it > 0L } ?: item.modifiedAt) in 1L..cutoff)
        }
    }
    val libraryGroups = remember(areaItems, area) {
        if (area == null || area == CacheArea.DATA) emptyList()
        else areaItems.bySize { it.storageBookId() }
    }
    val sourceNames = remember(repository, repository?.sources) {
        repository?.sources.orEmpty().associate { it.id to it.name }
    }
    val filteredGroups = remember(libraryGroups, term, known, catalogTitles, animeSources, area, sourceNames) {
        if (term.isBlank()) libraryGroups else libraryGroups.mapNotNull { group ->
            val identityMatch = storageBookTitle(group.key, area, group.value, known, catalogTitles).contains(term, ignoreCase = true) ||
                known[group.key]?.authors?.any { it.contains(term, ignoreCase = true) } == true
            if (identityMatch) group else {
                val matches = group.value.filter { item ->
                    val id = item.resource.sourceId
                    val label = if (item.isAnimeStorage()) animeSources[id] else sourceNames[id]
                    id.contains(term, ignoreCase = true) || label?.contains(term, ignoreCase = true) == true
                }
                if (matches.isEmpty()) null else StorageGroup(group.key, matches)
            }
        }.sortedByDescending { it.bytes }
    }
    // The same rows back navigation, selection, totals and the exact confirmation token.
    val scoped = remember(areaItems, book, source, filteredGroups, term) {
        when {
            book != null -> {
                val rows = filteredGroups.firstOrNull { it.key == book }?.value.orEmpty()
                if (source == null) rows else rows.filter { it.resource.sourceId == source }
            }
            term.isNotBlank() -> filteredGroups.flatMap { it.value }
            else -> areaItems
        }
    }
    val reviewedScope = remember(scoped, selected) { StorageReviewScope(scoped, selected) }
    val chosen = reviewedScope.chosen
    val reclaimable = reviewedScope.reclaimable
    val hasSelection = selected.active
    val includeLegacy = area == null && book == null && !hasSelection && snapshot?.legacyReclaimable == true
    val scopeBytes = reviewedScope.reclaimableBytes + (if (includeLegacy) snapshot?.coilUnclassifiedBytes ?: 0L else 0L)
    val bookTitle = book?.let { storageBookTitle(it, area, scoped, known, catalogTitles) }
    val sourceTitle = source?.let { id -> animeSources[id]?.takeIf { it.isNotBlank() } ?: id.ifBlank { "未归类来源" } }
    val scopeLabel = listOfNotNull(
        if (sourceTitle != null) "$bookTitle · $sourceTitle" else bookTitle ?: area?.label ?: "全部缓存",
        if (ageDays > 0) "闲置 ${ageDays} 天以上" else null,
        if (term.isNotBlank()) "匹配“${term.take(28)}”" else null,
        if (hasSelection) "选中 ${chosen.size} 项" else null,
    ).joinToString(" · ")
    val scopedArea = area
    val occupiedBytes = snapshot?.let { inventory ->
        when {
            hasSelection || book != null || filtered -> reviewedScope.bytes
            scopedArea != null -> inventory.areaBytes(scopedArea)
            else -> inventory.totalBytes + independentBytes
        }
    }
    fun previewClear() {
        if (!visible || !active || busy || loading || plan != null || scopeBytes <= 0L) return
        val protected = chosen.filter { it.protected }
        plan = StorageClearPlan(reclaimable.toList(), includeLegacy, if (includeLegacy) snapshot?.coilUnclassifiedBytes ?: 0L else 0L,
            protected.size, protected.sumOf { it.bytes }, scopeBytes, scopeLabel, snapshot?.legacyRevision, snapshot?.legacyStamp,
            reviewedScope.excluded)
    }
    fun applyClear(reviewed: StorageClearPlan) {
        if (plan !== reviewed || busy || !active || !visible || loading) return
        val handle = operations.clearStorageCache(store, imageLoader, reviewed.items,
            reviewed.legacy, reviewed.legacyRevision, reviewed.legacyStamp)
        if (handle.accepted) {
            plan = null
            selected = selected.without(reviewed.items)
            reviewedClear = handle.id to reviewed.label
            rejectedClearId = null
            notice = null
        } else {
            rejectedClearId = handle.id
            notice = ManagementNotice("已有清理任务，当前选择尚未提交", ManagementSignal.INFORMATION)
        }
    }
    LaunchedEffect(clearOperation?.id, clearOperation?.phase, visible, active) {
        val operation = clearOperation ?: return@LaunchedEffect
        if (!visible || !active || operation.active) return@LaunchedEffect
        val prefix = reviewedClear?.takeIf { it.first == operation.id }?.let { it.second + " · " }.orEmpty()
        fun terminalNotice(): ManagementNotice {
            val signal = when (operation.phase) {
                ApplicationOperationPhase.SUCCEEDED -> ManagementSignal.COMPLETE
                ApplicationOperationPhase.CANCELLED -> ManagementSignal.CANCELLED
                else -> ManagementSignal.ATTENTION
            }
            val fallback = when (signal) {
                ManagementSignal.COMPLETE -> "清理已结束，正在刷新用量"
                ManagementSignal.CANCELLED -> "清理已取消，正在核对实际释放量"
                else -> "清理未完成，请核对用量后重试"
            }
            return ManagementNotice(prefix + (operation.message ?: fallback), signal)
        }
        fun showResult(result: StorageCleanupResult) {
            if (!result.accountingComplete) {
                notice = ManagementNotice(prefix + "可能已释放部分内容，请刷新用量核对", ManagementSignal.ATTENTION)
                return
            }
            val summary = "已释放 ${storageBytes(result.freedBytes)}" + when {
                result.failed > 0 -> " · 部分内容未清理，请重试"
                result.skipped > 0 -> " · 使用中的内容已保留"
                else -> ""
            }
            notice = ManagementNotice(prefix + summary, if (result.failed > 0 || operation.phase == ApplicationOperationPhase.FAILED)
                ManagementSignal.ATTENTION else ManagementSignal.COMPLETE)
        }
        when (operation.phase) {
            ApplicationOperationPhase.SUCCEEDED, ApplicationOperationPhase.FAILED -> {
                try {
                    val result = operations.result<StorageCleanupResult>(operation.id)
                    if (result != null) showResult(result.await()) else notice = terminalNotice()
                } catch (failure: StorageCleanupFailure) {
                    showResult(failure.result)
                } catch (cancel: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    notice = terminalNotice()
                } catch (_: Exception) { notice = terminalNotice() }
            }
            ApplicationOperationPhase.CANCELLED -> notice = ManagementNotice(prefix + "清理已取消，正在核对实际释放量", ManagementSignal.CANCELLED)
            else -> notice = terminalNotice()
        }
        if (!operation.statusDurable) notice = notice?.let { it.copy(message = it.message + " · 操作状态未保存", signal = ManagementSignal.ATTENTION) }
        // This small outcome remains available across panel/page reopening; a new CACHE
        // operation or the registry's bounded terminal retention releases it.
    }
    MotionDialog(visible, onDismissRequest = ::back,
        properties = DialogProperties(usePlatformDefaultWidth = false), maximumWidth = if (platformKind == PlatformKind.DESKTOP) 940.dp else 560.dp,
        onClosed = {
            mounted = false
            onClosed()
        }) {
        BoxWithConstraints(Modifier.padding(horizontal = 12.dp)) {
            val desktop = platformKind == PlatformKind.DESKTOP
            val font = LocalMangaWindow.current.fontScale.coerceAtLeast(1f)
            val split = desktop && maxWidth >= 700.dp * font && maxHeight >= 320.dp * font
            val maximum = minOf(maxHeight, LocalMangaWindow.current.height * .9f, 680.dp)
            val railWidth = (maxWidth * .23f).coerceIn(174.dp * font, 226.dp * font)
            val metricColumns = split && maxWidth - railWidth >= 500.dp * font
            val short = maximum < 390.dp * font
            ReaderDialogSurface(Modifier.fillMaxWidth(), backdrop) {
                Row(Modifier.fillMaxWidth().then(if (split) Modifier.height(maximum) else Modifier.heightIn(max = maximum))) {
                if (split) {
                    val rail = rememberLazyListState()
                    val usageByArea = remember(snapshot) { snapshot?.let { inventory ->
                        CacheArea.entries.associateWith { storageBytes(inventory.areaBytes(it)) }
                    } }
                    val canNavigate = visible && active && plan == null
                    fun navigate(kind: CacheArea?) {
                        if (kind == area && book == null) return
                        selected = StorageSelection.Empty
                        source = null
                        book = null
                        area = kind
                    }
                    Box(Modifier.width(railWidth).fillMaxHeight().background(colors.surfaceContainerLow.copy(alpha = .70f))) {
                        LazyColumn(Modifier.fillMaxWidth(), state = rail, contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            item("heading") { Text("存储管理", Modifier.padding(start = 9.dp, top = 8.dp, bottom = 12.dp),
                                style = MaterialTheme.typography.titleMedium) }
                            item("overview") {
                                ManagementNavigationItem("存储概览", area == null, canNavigate, { navigate(null) }) {
                                    Icon(Icons.Outlined.Storage, null, Modifier.size(17.dp))
                                }
                            }
                            item("categories") { Text("缓存分类", Modifier.padding(start = 9.dp, top = 14.dp, bottom = 2.dp),
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant) }
                            items(CacheArea.entries, key = { it.name }) { kind ->
                                ManagementNavigationItem(kind.label, area == kind, canNavigate, { navigate(kind) },
                                    detail = usageByArea?.get(kind)) {
                                    Icon(areaIcon(kind), null, Modifier.size(17.dp),
                                        tint = if (area == kind) colors.primary else colors.onSurfaceVariant)
                                }
                            }
                        }
                        DesktopVerticalScrollbar(rail, Modifier.align(Alignment.CenterEnd))
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = if (metricColumns) 26.dp else 16.dp, vertical = if (split) 12.dp else 8.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                        if ((!split && area != null) || book != null || plan != null) MotionIconButton(::back,
                            modifier = Modifier.size(44.dp), tooltip = "返回") {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(20.dp))
                        }
                        PreferenceHeading(if (plan != null) "清理预览" else bookTitle
                            ?: area?.label ?: if (split) "存储概览" else "存储管理", Modifier.weight(1f))
                        MotionIconButton({ revision++ }, enabled = !busy && !loading && plan == null, modifier = Modifier.size(44.dp), tooltip = "刷新用量") {
                            MotionSwap(loading, Modifier.size(18.dp)) { working ->
                                if (working) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                                else Icon(Icons.Outlined.Refresh, "刷新用量", Modifier.size(18.dp))
                            }
                        }
                        MotionIconButton(onDismiss, modifier = Modifier.size(44.dp), tooltip = "关闭存储管理") {
                            Icon(Icons.Outlined.Close, "关闭存储管理", Modifier.size(20.dp))
                        }
                    }
                    val review = plan
                    val pending = clearOperation?.takeIf { it.active }
                    val status = pending?.let { work ->
                        val prefix = reviewedClear?.takeIf { it.first == work.id }?.let { it.second + " · " }.orEmpty()
                        val queued = work.phase == ApplicationOperationPhase.QUEUED
                        val message = when {
                            work.id == rejectedClearId -> "另一个清理任务正在执行，当前选择尚未提交"
                            queued -> "清理已排队"
                            else -> work.message ?: "正在清理，可关闭此页"
                        }
                        ManagementNotice(prefix + message, if (queued) ManagementSignal.QUEUED else ManagementSignal.WORKING)
                    } ?: notice
                    val feedback: @Composable () -> Unit = {
                        ManagementStatusRow(status) {
                            if (pending?.cancellable == true && pending.id != rejectedClearId) MotionTextButton(onClick = { operations.cancel(pending.id) }) {
                                Text("取消")
                            } else if (pending == null) MotionIconButton({ notice = null },
                                modifier = Modifier.size(40.dp), tooltip = "收起消息") {
                                Icon(Icons.Outlined.Close, "收起消息", Modifier.size(14.dp))
                            }
                        }
                    }
                    if (!short) feedback()
                    val usage: @Composable () -> Unit = {
                        val scopeName = when {
                            hasSelection -> "本页已选 ${chosen.size} 项"
                            filtered -> "筛选结果"
                            area == null && owned.any { it.loading } -> "已统计 · 其余读取中"
                            area == null && owned.any { it.bytes == null } -> "已统计 · 部分读取失败"
                            area == null -> "已管理空间"
                            else -> "已用"
                        }
                        val free = if (snapshot != null) storageBytes(scopeBytes) else if (loading) "正在统计…" else "用量未就绪"
                        Column(Modifier.fillMaxWidth().padding(top = if (metricColumns) 16.dp else 6.dp, bottom = if (metricColumns) 20.dp else 12.dp)
                            .then(if (desktop) Modifier else Modifier.background(colors.surfaceContainerLow, RoundedCornerShape(16.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp))) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(scopeName, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                    Text(occupiedBytes?.let(::storageBytes) ?: "—", style = mangaMetricValueStyle(if (metricColumns) 32.sp else 28.sp, if (metricColumns) 40.sp else 34.sp),
                                        color = colors.onSurface)
                                    if (!metricColumns) Text(if (snapshot == null) free else "可释放 $free",
                                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                                if (metricColumns) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("可释放", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                    Text(free, style = if (snapshot == null) MaterialTheme.typography.bodyMedium else mangaMetricValueStyle(28.sp, 40.sp),
                                        color = colors.onSurface)
                                }
                                MotionButton(::previewClear, enabled = active && visible && !busy && !loading && scopeBytes > 0L) {
                                    Text(if (hasSelection) "预览所选" else if (filtered) "预览筛选项" else "预览清理")
                                }
                            }
                            if (occupiedBytes != null) StorageUsageBar(occupiedBytes, scopeBytes, independentBytes,
                                overview = area == null && !hasSelection)
                            if (hasSelection) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                val excluded = reviewedScope.excluded
                                Text(if (excluded > 0) "另有 ${excluded} 项在其他页面或已变化，本次保留" else "仅清理本页选中项",
                                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                MotionTextButton(onClick = { selected = StorageSelection.Empty },
                                    enabled = active && visible && !busy && plan == null) { Text("清空选择") }
                            }
                        }
                    }
                    if (review == null && !short) usage()
                    MotionTabContent(StoragePane(area, book, source, plan, snapshot, scoped, filteredGroups),
                        modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                        contentKey = { listOf(it.area, it.book, it.source, it.review != null) },
                        order = { if (it.review != null) 4 else if (it.source != null) 3 else if (it.book != null) 2 else if (it.area != null) 1 else 0 },
                        fillContent = false, soft = true) { shown ->
                    val paneArea = shown.area
                    val paneBook = shown.book
                    val paneSource = shown.source
                    val paneReview = shown.review
                    val paneSnapshot = shown.snapshot
                    // A selection changes checkmarks and totals, never chapter order or the rows in the outgoing pane.
                    val paneItems = shown.items
                    val listing = paneReview == null && paneArea != null && paneArea != CacheArea.DATA
                    val dataGroups = remember(paneItems, paneArea, paneReview == null) {
                        if (paneArea == CacheArea.DATA && paneReview == null) paneItems.bySize {
                            dataCacheLabel(it.resource.auxiliaryOwnerId)
                        } else emptyList()
                    }
                    val books = shown.groups
                    val sourcesBySize = remember(paneItems, listing, paneBook, paneSource) {
                        if (listing && paneBook != null && paneSource == null && paneItems.any { it.isAnimeStorage() })
                            paneItems.bySize { it.resource.sourceId } else emptyList()
                    }
                    val directory = if (listing && paneBook != null) currentDetail?.takeIf { it.manga.id == paneBook }?.chapters else null
                    val chaptersById = remember(directory) {
                        buildMap<String, Chapter> {
                            for (chapter in directory.orEmpty()) {
                                if (chapter.id !in this) put(chapter.id, chapter)
                                for (variant in chapter.variants) if (variant.storageId !in this) put(variant.storageId, chapter)
                            }
                        }
                    }
                    val parts = remember(paneItems, listing, paneBook, sourcesBySize, chaptersById) {
                        if (!listing || paneBook == null || sourcesBySize.size > 1) emptyList() else
                            paneItems.groupBy { it.storagePartId() to it.resource.sourceId }.entries
                                .sortedBy { chaptersById[it.key.first]?.index ?: Int.MAX_VALUE }
                    }
                    val hasEligible = remember(paneItems) { paneItems.any { !it.protected } }
                    val list = remember(paneArea, paneBook, paneSource, paneReview) {
                        if (paneReview != null) LazyListState() else {
                            val route = listOf(paneArea?.name, paneBook, paneSource)
                            val saved = routes.remove(route) ?: LazyListState()
                            routes[route] = saved
                            while (routes.size > 16) routes.remove(routes.keys.first())
                            saved
                        }
                    }
                    Box(Modifier.fillMaxWidth()) {
                    LazyColumn(Modifier.fillMaxWidth().padding(end = if (desktop) 12.dp else 0.dp),
                        state = list, contentPadding = PaddingValues(bottom = 8.dp)) {
                        if (paneReview == null && short) item("usage") { usage() }
                        if (short && status != null) item("notice") { feedback() }
                        if (listing && paneBook == null && (libraryGroups.isNotEmpty() || filtered || showAge)) {
                            item("find-work") {
                                val editable = active && visible && !busy && !loading && paneArea == area && book == null && plan == null
                                Column(Modifier.fillMaxWidth()) {
                                    if (showAge) CollectionTabs(listOf("全部", "闲置 7 天", "闲置 30 天"),
                                        when (ageDays) { 7 -> 1; 30 -> 2; else -> 0 }, { position ->
                                            if (editable) ageDays = when (position) { 1 -> 7; 2 -> 30; else -> 0 }
                                        }, Modifier.fillMaxWidth(), enabled = editable)
                                    if (search.isNotEmpty() || libraryGroups.size >= 3) ChapterSearchField(
                                        query = search, onQuery = { if (editable) search = it }, focusRequest = 0,
                                        active = editable, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        placeholder = "查作品、作者或来源", subject = "缓存作品")
                                }
                            }
                        }
                        if (paneReview == null && paneArea != null && hasEligible) {
                            item("manage-current") {
                                val every = selected.covers(paneItems)
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (paneBook == null) "按占用由大到小" else "仅选择可清理的项目",
                                        Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                                        color = colors.onSurfaceVariant)
                                    MotionTextButton(onClick = {
                                        if (active && visible && !busy && plan == null && paneArea == area && paneBook == book && paneSource == source)
                                            selected = selected.toggle(paneItems)
                                    }, enabled = visible && active && !busy && !loading && plan == null) {
                                        Text(if (every) "取消本页选择" else "全选本页")
                                    }
                                }
                            }
                        }
                        if (paneReview != null) {
                            item("review") {
                                Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Column(Modifier.fillMaxWidth().then(if (desktop) Modifier.padding(vertical = 6.dp) else
                                        Modifier.background(colors.surfaceContainerLow, RoundedCornerShape(14.dp)).padding(16.dp)),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text(paneReview.label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                        if (metricColumns) Row(verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Text(storageBytes(paneReview.estimatedBytes), style = mangaMetricValueStyle(33.sp, 41.sp))
                                            Text("预计释放", style = MaterialTheme.typography.titleSmall)
                                        } else Text("预计释放 ${storageBytes(paneReview.estimatedBytes)}", style = MaterialTheme.typography.headlineSmall)
                                        val count = "${paneReview.items.size} 项缓存" + if (paneReview.legacy) " · 含旧版图片缓存" else ""
                                        Text(count, style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (paneReview.excluded > 0) Text("保留其他页面或已变化的 ${paneReview.excluded} 项选择",
                                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    if (paneReview.protectedCount > 0) StorageLine("正在使用 · 保留",
                                        "${paneReview.protectedCount} 项受保护", storageBytes(paneReview.protectedBytes))
                                    val groups = remember(paneReview) {
                                        paneReview.items.bySize {
                                            if (it.resource.area == CacheArea.DATA) dataCacheLabel(it.resource.auxiliaryOwnerId)
                                            else it.resource.area.label
                                        }
                                    }
                                    groups.forEach { group ->
                                        StorageLine(group.key, "${group.value.size} 项", storageBytes(group.bytes))
                                    }
                                    if (paneReview.legacy) StorageLine("旧版图片缓存", "无可靠作品归属，空闲时清理", storageBytes(paneReview.legacyBytes))
                                    Text("当前阅读、正在播放或准备的番剧片段、使用中的增强结果与处理文件会保留。已下载内容、本地导入、游戏存档与模型独立保留。",
                                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                        } else if (paneArea == null) {
                            if (paneSnapshot != null) item("automatic-images") {
                                val age = paneSnapshot.imageRetentionMillis
                                val room = paneSnapshot.budgetBytes - paneSnapshot.totalBytes
                                val note = if (age > 0L) "闲置 ${age / 3_600_000L} 小时后自动回收 · 使用中保留"
                                    else "未启用按时回收 · 容量管理独立生效"
                                Column(Modifier.fillMaxWidth()) {
                                    StorageLine("共享缓存", "预算 ${storageBytes(paneSnapshot.budgetBytes)} · 独立下载另计",
                                        if (room < 0L) "超出 ${storageBytes(-room)}" else "余量 ${storageBytes(room)}")
                                    StorageLine("阅读图片与封面", note,
                                        if (age > 0L) "到期 ${storageBytes(paneSnapshot.expiredImageBytes)}" else "")
                                }
                            }
                            if (location != null) item("data-location") {
                                StorageLocationSection(location, enabled = active && visible && !busy)
                            }
                            if (!split) items(CacheArea.entries, key = { it.name }) { kind ->
                                StorageNavigationRow(kind.label, when (kind) {
                                    CacheArea.ANIME -> "按作品与剧集管理 · 使用中的片段保留"
                                    CacheArea.READING -> "原图 · 脚本与解密图片"
                                    CacheArea.ARTWORK -> "封面 · 用户头像"
                                    CacheArea.DATA -> "推荐 · 榜单 · 目录 · 评分与评论"
                                    CacheArea.PANELS -> "识别坐标，可重新生成"
                                    CacheArea.ENHANCEMENT -> "增强衍生内容 · 原始下载独立保留"
                                }, paneSnapshot?.let { storageBytes(it.areaBytes(kind)) } ?: "—", areaIcon(kind), true) {
                                    area = kind; selected = StorageSelection.Empty
                                }
                            }
                            if ((paneSnapshot?.coilUnclassifiedBytes ?: 0L) > 0L) item("legacy") {
                                StorageLine("旧版图片缓存", if (paneSnapshot?.legacyReclaimable == true) "归属会在再次使用后补齐" else "正在使用，稍后可清理",
                                    storageBytes(paneSnapshot?.coilUnclassifiedBytes ?: 0L))
                            }
                            if (split) item("offline-heading") { Text("独立存储", Modifier.padding(top = 8.dp, bottom = 3.dp),
                                style = MaterialTheme.typography.titleSmall) }
                            item("offline") { StorageNavigationRow("漫画离线下载", "独立保存 · 不自动回收",
                                offline.label, Icons.Outlined.Download, !busy, onDownloads) }
                            item("anime-offline") { StorageNavigationRow("番剧离线下载", "原视频与下载中内容 · 不自动回收",
                                animeOffline.label, Icons.Outlined.Download,
                                !busy && onAnimeDownloads != null, { onAnimeDownloads?.invoke() }) }
                            if (novelOffline != null && onNovelDownloads != null) item("novel-offline") {
                                StorageNavigationRow("轻小说离线下载", "已存章节与本地导入副本", novelOffline.label,
                                    Icons.AutoMirrored.Outlined.MenuBook, !busy, onNovelDownloads)
                            }
                            if (galStorage != null && onGalStorage != null) item("game-storage") {
                                StorageNavigationRow("Galgame 管理", "应用内受管文件与存档 · 外部目录除外", galStorage.label,
                                    Icons.Outlined.SportsEsports, !busy, onGalStorage)
                            }
                            if (PanelReadingAvailable) item("models") { StorageNavigationRow("模型与组件", "按需下载", storageBytes(modelStates.values.sumOf { it.bytes } +
                                runtimeStates.values.sumOf { it.bytes }), Icons.Outlined.Extension, !busy, onModels) }
                            item("backend-census") {
                                val inventory = paneSnapshot
                                if (inventory != null) {
                                    val columns = if (metricColumns) 3 else 2
                                    val buckets = remember(inventory, columns) {
                                        listOf(
                                            "原图与封面" to (inventory.backendBytes(CacheBackend.COIL) + inventory.coilUnclassifiedBytes),
                                            "脚本素材" to inventory.backendBytes(CacheBackend.SCRIPT),
                                            "JM 解密" to inventory.backendBytes(CacheBackend.JM),
                                            "分镜" to inventory.backendBytes(CacheBackend.PANEL),
                                            "番剧" to inventory.areaBytes(CacheArea.ANIME),
                                            "目录" to (inventory.backendBytes(CacheBackend.CATALOG) + inventory.catalogBytes),
                                            "增强" to inventory.areaBytes(CacheArea.ENHANCEMENT),
                                            "数据" to inventory.dataOwnerBytes,
                                        ).filter { it.second > 0L }.sortedByDescending { it.second }.chunked(columns)
                                    }
                                    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text("存储构成", style = MaterialTheme.typography.labelMedium,
                                            color = colors.onSurfaceVariant)
                                        buckets.forEach { slice ->
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                slice.forEach { (name, bytes) ->
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                        Text(name, style = MaterialTheme.typography.labelSmall,
                                                            color = colors.onSurfaceVariant)
                                                        Text(storageBytes(bytes), style = MaterialTheme.typography.labelLarge)
                                                        val share = (bytes.toDouble() / inventory.totalBytes.coerceAtLeast(1L)).toFloat()
                                                        Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape)
                                                            .background(colors.surfaceContainerHighest)) {
                                                            Spacer(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight()
                                                                .background(colors.primary))
                                                        }
                                                    }
                                                }
                                                repeat(columns - slice.size) { Spacer(Modifier.weight(1f)) }
                                            }
                                        }
                                    }
                                }
                            }
                            item("budget") {
                                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("索引与写入 " + (paneSnapshot?.let { storageBytes(it.indexBytes + it.temporaryBytes) } ?: "—"),
                                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("内存图片 ${imageLoader.memoryCache?.size?.let(::storageBytes) ?: "—"}", Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                        MotionTextButton(onClick = {
                                            if (!active || !visible || clearingMemory) return@MotionTextButton
                                            clearingMemory = true
                                            scope.launch {
                                                try {
                                                    val released = experience.clearDecodedMemory().await()
                                                    notice = ManagementNotice("已释放 ${storageBytes(released)} 缓存引用", ManagementSignal.COMPLETE)
                                                } catch (cancel: CancellationException) { throw cancel }
                                                catch (_: Exception) { notice = ManagementNotice("内存清理未完成，请重试", ManagementSignal.ATTENTION) }
                                                finally { clearingMemory = false }
                                            }
                                        }, enabled = active && visible && !busy && !clearingMemory,
                                            modifier = Modifier.heightIn(min = 44.dp)) {
                                            Text(if (clearingMemory) "正在清理" else "清理解码缓存")
                                        }
                                    }
                                    if (paneSnapshot?.pending == true || (paneSnapshot?.totalBytes ?: 0L) > (paneSnapshot?.budgetBytes ?: Long.MAX_VALUE))
                                        Text("暂不能清理的内容已保留，条件允许后继续回收", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                        } else if (paneArea == CacheArea.DATA) {
                            items(dataGroups, key = { "data:" + it.key }) { group ->
                                val held = group.value.count { it.protected }
                                val detail = "${group.value.size} 项" + if (held > 0) " · $held 项受保护" else ""
                                StorageSelectionRow(group.key, detail, storageBytes(group.bytes),
                                    selected.covers(group.value), held == group.value.size) {
                                    if (active && visible && !busy && plan == null) selected = selected.toggle(group.value)
                                }
                            }
                            val unowned = (paneSnapshot?.areaBytes(CacheArea.DATA) ?: 0L) - dataGroups.sumOf { it.bytes }
                            if (unowned > 0L) item("held") {
                                StorageLine("其余文件", "正在写入或暂未归类 · 保留", storageBytes(unowned))
                            } else if (dataGroups.isEmpty()) item("empty") { StorageEmpty(loading) }
                        } else if (paneBook == null) {
                            if (books.isEmpty()) item("empty") {
                                if (filtered && !loading) StorageLine("没有匹配的缓存", "可更换关键词或清除筛选", "")
                                else StorageEmpty(loading)
                            }
                            items(books, key = { "book:" + it.key }) { group ->
                                val anime = group.anime
                                val manga = if (anime) null else known[group.key]
                                val chapters = group.value.map { it.storagePartId() }.filter { it.isNotBlank() }.distinct().size
                                val sources = group.value.map { it.resource.sourceId }.filter { it.isNotBlank() }.distinct().size
                                val detail = when {
                                    anime -> listOfNotNull(chapters.takeIf { it > 0 }?.let { "$it 集" },
                                        sources.takeIf { it > 0 }?.let { "$it 个来源" }).joinToString(" · ").ifBlank { "缓存归属待恢复" }
                                    paneArea == CacheArea.ENHANCEMENT -> "${group.value.size} 项增强与处理文件"
                                    chapters > 0 -> "$chapters 章 · ${group.value.size} 张"
                                    else -> "${group.value.size} 项"
                                }
                                val held = group.held
                                StorageBookRow(manga, repository, storageBookTitle(group.key, paneArea, group.value, known, catalogTitles),
                                    detail + if (held > 0L) " · 保留 ${storageBytes(held)}" else "",
                                    storageBytes(group.bytes), selected.covers(group.value),
                                    group.value.all { it.protected }, onSelect = {
                                        if (visible && active && !busy && plan == null) selected = selected.toggle(group.value)
                                    }, onOpen = { book = group.key; source = null })
                            }
                        } else if (sourcesBySize.size > 1) {
                            items(sourcesBySize, key = { "source:" + it.key }) { group ->
                                val title = animeSources[group.key]?.takeIf { it.isNotBlank() } ?: group.key.ifBlank { "未归类来源" }
                                val episodes = group.value.map { it.storagePartId() }.filter { it.isNotBlank() }.distinct().size
                                val held = group.value.filter { it.protected }.sumOf { it.bytes }
                                val detail = (if (episodes > 0) "$episodes 集" else "未归类片段") +
                                    if (held > 0L) " · 保留 ${storageBytes(held)}" else ""
                                StorageBookRow(null, null, title, detail, storageBytes(group.bytes),
                                    selected.covers(group.value),
                                    group.value.all { it.protected }, onSelect = {
                                        if (visible && active && !busy && plan == null) selected = selected.toggle(group.value)
                                    }, onOpen = { source = group.key })
                            }
                        } else {
                            items(parts, key = { it.key.first + "\u0000" + it.key.second }) { group ->
                                val chapter = chaptersById[group.key.first]
                                val anime = group.value.any { it.isAnimeStorage() }
                                val title = if (anime) {
                                    group.value.firstNotNullOfOrNull { row ->
                                        row.animeEntry?.episodeTitle?.takeIf { it.isNotBlank() }
                                            ?: row.auxiliaryEntry?.partTitle?.takeIf { it.isNotBlank() }
                                    } ?: if (group.key.first.isBlank()) "未归类番剧片段" else "已缓存剧集"
                                } else {
                                    chapter?.title ?: if (paneArea == CacheArea.ENHANCEMENT) "增强与处理文件"
                                        else if (group.key.first.isBlank()) "未归类图片" else "缓存章节"
                                }
                                val source = (if (anime) animeSources[group.key.second]
                                    else repository?.sources?.firstOrNull { it.id == group.key.second }?.name)
                                    ?.takeIf { it.isNotBlank() } ?: group.key.second.ifBlank { "未归类来源" }
                                val temporary = group.value.filter { it.auxiliaryEntry?.temporary == true }.sumOf { it.bytes }
                                val held = group.value.filter { it.protected }.sumOf { it.bytes }
                                val detail = "$source · ${group.value.size} ${if (anime || paneArea == CacheArea.ENHANCEMENT) "项" else "张"}" +
                                    (if (temporary > 0L) " · 临时 ${storageBytes(temporary)}" else "") +
                                    (if (held > 0L && group.value.any { !it.protected }) " · 保留 ${storageBytes(held)}" else "")
                                StorageSelectionRow(title, detail, storageBytes(group.value.sumOf { it.bytes }),
                                    selected.covers(group.value),
                                    group.value.all { it.protected }) {
                                    if (visible && active && !busy && plan == null) selected = selected.toggle(group.value)
                                }
                            }
                        }
                    }
                    if (desktop) DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd))
                    }
                    }
                    if (review != null) Row(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        if (split) MotionTextButton(onClick = ::back, enabled = !busy) { Text("返回选择") }
                        MotionButton({ applyClear(review) }, enabled = visible && active && !busy && !loading,
                            modifier = if (split) Modifier else Modifier.fillMaxWidth()) {
                            if (busy) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                            else Text("确认释放 ${storageBytes(review.estimatedBytes)}")
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun StorageLocationSection(location: StorageLocationController, enabled: Boolean) {
    val status by location.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var saving by remember(location) { mutableStateOf(false) }
    var error by remember(location) { mutableStateOf<String?>(null) }
    fun submit(change: suspend () -> Unit) {
        if (!enabled || saving) return
        saving = true
        error = null
        scope.launch {
            try { change() }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { error = failure.message ?: "无法保存存储位置，请重试。" }
            finally { saving = false }
        }
    }
    val folderPicker = rememberFolderPicker { selected ->
        if (selected != null) submit { location.schedule(selected) }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SettingsLinkRow("数据存储位置", status.currentPath, Icons.Outlined.FolderOpen,
            enabled = enabled && !saving) { folderPicker.launch(null) }
        val pending = status.pendingPath
        if (pending != null) {
            Text("迁移至 $pending", style = MaterialTheme.typography.bodySmall)
            Text("退出所有 Kayo 窗口后再次启动，校验副本后切换。漫画和番剧下载随数据迁移，原目录保留。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            MotionTextButton(onClick = { submit { location.cancel() } }, enabled = enabled && !saving) {
                Text("取消迁移计划")
            }
        }
        (error ?: status.issue)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
    }
}

@Composable
private fun StorageNavigationRow(title: String, detail: String, size: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, interactionSource = interaction,
        indication = null, onClick = onClick).motionPress(interaction, enabled)
        .padding(vertical = 10.dp, horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (platformKind == PlatformKind.DESKTOP) Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else SettingsRowIcon(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(size, style = mangaMetricValueStyle(), color = MaterialTheme.colorScheme.onSurface)
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StorageLine(title: String, detail: String, size: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(size, style = mangaMetricValueStyle(), color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun StorageBookRow(manga: Manga?, repository: dev.mangaflow.data.UnifiedMangaRepository?, title: String, detail: String, size: String, selected: Boolean, protected: Boolean,
    onSelect: () -> Unit, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().then(if (selected && !protected)
        Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = .09f), RoundedCornerShape(8.dp)) else Modifier),
        verticalAlignment = Alignment.CenterVertically) {
        StorageSelect(selected, protected, onSelect)
        val interaction = remember { MutableInteractionSource() }
        Row(Modifier.weight(1f).clickable(interactionSource = interaction, indication = null, onClick = onOpen)
            .motionPress(interaction).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (manga != null && repository != null) MangaCover(manga, repository,
                Modifier.size(32.dp, 44.dp).clip(RoundedCornerShape(5.dp)), ContentScale.Crop)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(size, style = mangaMetricValueStyle(), color = MaterialTheme.colorScheme.onSurface)
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp))
        }
    }
}

@Composable
private fun StorageSelectionRow(title: String, detail: String, size: String, selected: Boolean, protected: Boolean, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().then(if (selected && !protected)
        Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = .09f), RoundedCornerShape(8.dp)) else Modifier),
        verticalAlignment = Alignment.CenterVertically) {
        StorageSelect(selected, protected, onSelect)
        Box(Modifier.weight(1f).clickable(enabled = !protected, onClick = onSelect)) {
            StorageLine(title, detail, size)
        }
    }
}

@Composable
private fun StorageSelect(selected: Boolean, protected: Boolean, onSelect: () -> Unit) {
    MotionIconButton(onSelect, enabled = !protected, modifier = Modifier.size(44.dp), tooltip = if (protected) "受保护，暂不能清理" else if (selected) "取消选择" else "选择清理") {
        Icon(if (protected) Icons.Outlined.Lock else if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            if (protected) "受保护" else if (selected) "已选择" else "未选择", Modifier.size(18.dp), tint = if (selected && !protected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StorageEmpty(loading: Boolean) { Text(if (loading) "正在统计…" else "暂无缓存", Modifier.padding(vertical = 24.dp),
    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }

private fun StoredCacheItem.isAnimeStorage(): Boolean = resource.area == CacheArea.ANIME ||
    resource.auxiliaryOwnerId in setOf("enhanced-video-v1", "anime-online-windows") || auxiliaryEntry?.content == "anime"

private fun StoredCacheItem.storageBookId(): String = if (isAnimeStorage())
    ANIME_BOOK_PREFIX + (animeEntry?.subjectId?.takeIf { it.isNotBlank() } ?: auxiliaryEntry?.workId.orEmpty())
    else resource.mangaId.ifBlank { UNCLASSIFIED }

private fun StoredCacheItem.storagePartId(): String = animeEntry?.episodeId?.takeIf { it.isNotBlank() }
    ?: auxiliaryEntry?.partId?.takeIf { it.isNotBlank() } ?: resource.chapterId

private fun storageBookTitle(id: String, area: CacheArea?, rows: List<StoredCacheItem>, known: Map<String, Manga>,
    catalogTitles: Map<String, String>): String {
    if (id.startsWith(ANIME_BOOK_PREFIX) || rows.any { it.isAnimeStorage() }) return rows.firstNotNullOfOrNull { row ->
        row.animeEntry?.subjectTitle?.takeIf { it.isNotBlank() }
            ?: row.auxiliaryEntry?.workTitle?.takeIf { it.isNotBlank() }
    } ?: if (id == ANIME_BOOK_PREFIX) "未归类番剧" else "已缓存番剧"
    return known[id]?.title ?: catalogTitles[id] ?: if (id == UNCLASSIFIED) {
        if (area == CacheArea.ENHANCEMENT) "未归类增强内容" else "未归类图片"
    } else "已缓存作品"
}

private fun dataCacheLabel(owner: String) = when (owner) {
    "catalog" -> "漫画章节目录"
    "browse" -> "推荐与搜索列表"
    "metadata" -> "作品资料与评论"
    "rankings" -> "站点榜单"
    "copy-shelf-display" -> "拷贝书架列表"
    "anime-metadata" -> "番剧资料"
    else -> "其他可重建资料"
}

private fun areaIcon(area: CacheArea) = when (area) {
    CacheArea.ANIME -> Icons.Outlined.PlayCircleOutline
    CacheArea.READING -> Icons.Outlined.Image
    CacheArea.ARTWORK -> Icons.Outlined.AccountCircle
    CacheArea.DATA -> Icons.Outlined.Storage
    CacheArea.PANELS -> Icons.Outlined.CropFree
    CacheArea.ENHANCEMENT -> Icons.Outlined.AutoAwesome
}
internal fun storageBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "${bytes * 10L / (1024L * 1024 * 1024) / 10.0} GB"
    bytes >= 1024L * 1024 -> "${bytes / (1024L * 1024)} MB"
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}
private const val UNCLASSIFIED = "\u0000unclassified"
private const val ANIME_BOOK_PREFIX = "\u0000anime:"
