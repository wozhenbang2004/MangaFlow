package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.paneChange
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.rememberReadingMatches
import dev.mangaflow.ui.searchMatchText
import dev.mangaflow.ui.storageBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private class OfflineInspection(val targets: List<NovelDownload>) {
    // Only the small progress caption observes this flow. A new check cannot
    // inherit late scan updates after a filter change, cancellation or exit.
    val scanned = MutableStateFlow(0)
}

@Composable
private fun OfflineInspectionProgress(check: OfflineInspection, inset: Dp) {
    val scanned by check.scanned.collectAsState()
    Text("检查正文与插图 · $scanned / ${check.targets.size} 章",
        Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 6.dp),
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
}

private enum class OfflineFilter(val label: String) {
    ALL("全部"), PENDING("未完成"), SAVED("已下载"), PAUSED("暂停"), FAILED("异常"), ACTIVE("进行中");

    fun includes(job: NovelDownloadJob): Boolean = when (this) {
        ALL, PENDING -> true
        SAVED -> false
        PAUSED -> job.status == NovelDownloadStatus.PAUSED
        FAILED -> job.status == NovelDownloadStatus.FAILED
        ACTIVE -> job.isActive
    }
}

private data class OfflineSearchRow(
    val key: NovelChapterKey, val book: NovelBook, val chapter: NovelChapter, val volume: String?,
)

@Composable
private fun rememberOfflineHits(
    queue: List<NovelDownloadJob>, saved: List<NovelDownload>, terms: List<String>, sourceLabel: (String) -> String,
): Set<NovelChapterKey>? {
    // Status and insertion order are not search fields. Keep the same text index
    // through a pause, retry or move from queue to archive, including pinyin queries.
    val records = remember(queue, saved) {
        buildMap {
            saved.forEach { item ->
                val row = OfflineSearchRow(item.downloadKey, item.book, item.chapter, item.order?.volumeTitle)
                put(row.key, row)
            }
            queue.forEach { item ->
                val row = OfflineSearchRow(item.key, item.book, item.chapter, item.order?.volumeTitle)
                put(row.key, row)
            }
        }
    }
    val rows = remember(records) { records.values.toList() }
    val hits = rememberReadingMatches(rows, terms, keepPrevious = false) {
        it.book.searchFields(sourceLabel(it.book.sourceId), it.chapter) + "\n" + it.volume.orEmpty()
    }
    return remember(hits) { hits?.mapTo(mutableSetOf(), OfflineSearchRow::key) }
}

private data class OfflineVolume(
    val id: String, val title: String?, val entries: List<NovelDownload>, val damaged: Int,
)

// Choose from the visible, installed editions only. The recent branch selected by
// sync can legitimately differ from the position saved separately for that chapter.
private class OfflineReading(
    saved: List<NovelDownload>, recent: Map<NovelBookKey, NovelCheckpoint>,
    chapters: Map<NovelReadingLocation, NovelCheckpoint>,
) {
    val resume = mutableMapOf<NovelBookKey, NovelDownload>()
    private val points = mutableMapOf<NovelReadingLocation, NovelCheckpoint>()
    fun position(entry: NovelDownload) = points[entry.location]

    init {
        for (entry in saved) {
            val key = entry.book.key
            val id = entry.location
            val last = recent[key]
            val point = last?.takeIf(entry::matches) ?: chapters[id]?.takeIf(entry::matches) ?: continue
            points[id] = point
            val current = resume[key]?.let(::position)
            if (current == null || point === last || current !== last && point.updatedAt > current.updatedAt) {
                resume[key] = entry
            }
        }
    }
}

private data class OfflineWork(
    val book: NovelBook, val jobs: List<NovelDownloadJob>, val volumes: List<OfflineVolume>,
    val saved: Int, val failures: Int, val active: Int,
) {
    val key = book.key.homeResumeKey()
    val damaged = volumes.sumOf { it.damaged }
    // A queued chapter and a saved chapter can have the same name and ID.
    // Reuse the provider title where available and qualify duplicates by this list's order.
    val volumeLabels: Map<String, String> = run {
        val titles = linkedMapOf<String, String>()
        volumes.forEach { titles[it.id] = it.title.orEmpty().trim() }
        jobs.forEach { job ->
            if (titles[job.volumeId].isNullOrBlank()) titles[job.volumeId] = job.order?.volumeTitle.orEmpty().trim()
        }
        val counts = titles.values.groupingBy { it }.eachCount()
        titles.entries.mapIndexed { index, (id, name) ->
            id to when {
                name.isBlank() -> if (titles.size > 1) "离线分卷 ${index + 1}" else ""
                counts.getValue(name) > 1 -> "${index + 1} · $name"
                else -> name
            }
        }.toMap()
    }
    val summary = listOfNotNull(
        "进行中 $active".takeIf { active > 0 },
        "暂停 ${jobs.size - failures - active}".takeIf { jobs.size > failures + active },
        "失败 $failures".takeIf { failures > 0 },
        "文件异常 $damaged 章".takeIf { damaged > 0 },
        "已下载 ${saved - damaged} 章".takeIf { saved > damaged },
    ).joinToString(" · ")
}

// Sorting archives is independent of a pause, retry or other task-state transition.
private fun offlineArchiveIndex(
    saved: List<NovelDownload>, damaged: Set<NovelDownload>,
): Map<NovelBookKey, List<OfflineVolume>> =
    saved.groupBy { it.book.key }.mapValues { (_, chapters) ->
        val byId = chapters.associateBy { it.volumeId to it.chapter.id }
        chapters.offlineVolumes().map { volume ->
            val entries = volume.chapters.map { byId.getValue(volume.id to it.id) }
            val title = entries.firstNotNullOfOrNull { it.order?.volumeTitle?.takeIf(String::isNotBlank) }
            OfflineVolume(volume.id, title, entries, entries.count { it in damaged })
        }
    }

private class OfflineDirectory(
    val rows: List<NovelDownload>, damaged: Set<NovelDownload>, readable: List<NovelDownload>,
    positions: Map<NovelBookKey, NovelCheckpoint>, chapters: Lazy<Map<NovelReadingLocation, NovelCheckpoint>>,
) {
    val books = offlineArchiveIndex(rows, damaged)
    val reading = if (readable.isEmpty()) null else OfflineReading(readable, positions, chapters.value)
}

/** Keep the current list mounted during a normal download (newest first).
 * Never retain removed/repaired generations, different queries or old cursors. */
@Composable
private fun rememberOfflineDirectory(
    rows: List<NovelDownload>, damaged: Set<NovelDownload>, readable: List<NovelDownload>,
    positions: Map<NovelBookKey, NovelCheckpoint>, progress: List<NovelCheckpoint>,
    filter: OfflineFilter, terms: List<String>, active: Boolean,
): OfflineDirectory? {
    if (rows.isEmpty()) return null
    val chapters = remember(progress) { lazy { progress.associateBy { it.location } } }
    val visible = if (filter == OfflineFilter.FAILED) emptyList() else readable
    if (rows.size <= 300 && (visible.isEmpty() || progress.size <= 500)) {
        return remember(rows, damaged, positions, chapters) { OfflineDirectory(rows, damaged, visible, positions, chapters) }
    }
    var ready by remember(filter, terms, damaged, positions, chapters) { mutableStateOf<OfflineDirectory?>(null) }
    LaunchedEffect(active, rows, filter, terms, damaged, positions, chapters) {
        if (active && ready?.rows != rows) {
            ready = withContext(Dispatchers.Default) { OfflineDirectory(rows, damaged, visible, positions, chapters) }
        }
    }
    val result = ready ?: return null
    return remember(rows, result) {
        val shift = rows.size - result.rows.size
        result.takeIf { shift >= 0 && result.rows.indices.all { i -> result.rows[i] === rows[i + shift] } }
    }
}

// WorkManager may be waiting for connectivity before it even starts the worker.
// Only this caption observes the passive system signal, never the whole list.
@Composable
private fun OfflineQueueCaption(text: String, modifier: Modifier, waiting: Boolean) {
    val offline = if (waiting) {
        val policy = ExperiencePolicyStore.get(LocalMangaContext.current)
        val signal = remember(policy) { policy.usage.map { it.resources.networkAvailable == false }.distinctUntilChanged() }
        signal.collectAsState(policy.usage.value.resources.networkAvailable == false).value
    } else false
    Text(if (offline) "等待联网 · $text" else text, modifier, style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// Queue entries keep their original instances for the writer's identity checks on retry.
private fun offlineWorks(
    jobs: List<NovelDownloadJob>, archives: Map<NovelBookKey, List<OfflineVolume>>,
): List<OfflineWork> {
    val tasks = jobs.groupBy { it.book.key }
    return (tasks.keys + archives.keys).map { key ->
        val workJobs = tasks[key].orEmpty()
        val volumes = archives[key].orEmpty()
        val book = workJobs.firstOrNull()?.book ?: volumes.first().entries.first().book
        OfflineWork(book, workJobs, volumes, volumes.sumOf { it.entries.size },
            workJobs.count { it.status == NovelDownloadStatus.FAILED }, workJobs.count { it.isActive })
    }
}

@Composable
internal fun NovelOfflinePane(
    saved: List<NovelDownload>,
    damaged: Set<NovelDownload>,
    downloads: Map<NovelChapterKey, NovelDownloadJob>,
    loading: Boolean,
    notice: String?,
    positions: Map<NovelBookKey, NovelCheckpoint>,
    chapterProgress: List<NovelCheckpoint>,
    sourceLabel: (String) -> String,
    terms: List<String>,
    inset: Dp,
    clear: () -> Unit,
    onOpenBook: (NovelBook) -> Unit,
    onResume: (NovelCheckpoint) -> Unit,
    onOpenDownload: (NovelDownload, NovelCheckpoint?) -> Unit,
    onRemoveDownload: (NovelOfflineRemoval) -> Unit,
    onInspectDownloads: NovelArchiveInspector,
    onRepairDownloads: (List<NovelDownload>) -> Unit,
    onChangeDownloads: NovelDownloadAction,
    onRestartDownloads: () -> Unit,
    backdrop: HazeState,
    active: Boolean,
    importRevision: Int,
    shelf: List<NovelBook>,
    onRestoreShelf: (NovelBook) -> Unit,
    onRepairLocal: ((String) -> Unit)?,
) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val filter = OfflineFilter.entries[index]
    val labels = remember { OfflineFilter.entries.map { it.label } }
    val highlight = remember(terms) { terms.joinToString(" ") }
    val listPositions = rememberSaveableStateHolder()
    val colors = MaterialTheme.colorScheme
    val installed = remember(saved, damaged) { if (damaged.isEmpty()) saved else saved + damaged }
    val inventory = rememberNovelOfflineInventory(installed, active, importRevision)
    val savedLocal = remember(shelf) { shelf.filter { it.sourceId == "local_novel" }.associateBy(NovelBook::id) }
    val imports = rememberReadingMatches(inventory.imports.orEmpty(), terms, savedLocal, keepPrevious = false) {
        val label = listOfNotNull("本地导入", it.format).joinToString(" ")
        (it.book ?: savedLocal[it.id])?.searchFields(label) ?: "$label ${it.id.take(8)}"
    }
    val local = if (filter == OfflineFilter.ALL) imports.orEmpty() else emptyList()
    // A queued repair may still have an old unreadable archive in the index.
    // Keep its transfer controls until the queue relinquishes this chapter.
    val queue = remember(downloads) { downloads.values.toList() }
    val available = remember(installed, downloads.keys) {
        if (downloads.isEmpty()) installed else installed.filterNot {
            it.downloadKey in downloads
        }
    }
    val searching = terms.isNotEmpty()
    val hits = if (searching) rememberOfflineHits(queue, available, terms, sourceLabel) else null
    val searchingNow = searching && (hits == null || filter == OfflineFilter.ALL && imports == null)
    // Apply the search to all statuses before narrowing. Actions use these live
    // job objects, never the records captured by the asynchronous text index.
    val matchingJobs = remember(queue, hits, searching) {
        if (searching) queue.filter { hits?.contains(it.key) == true } else queue
    }
    val matchingSaved = remember(available, hits, searching) {
        if (searching) available.filter { hits?.contains(it.downloadKey) == true } else available
    }
    val broken = remember(matchingSaved, damaged) {
        if (damaged.isEmpty()) emptyList() else matchingSaved.filter { it in damaged }
    }
    val readable = remember(matchingSaved, damaged) {
        if (damaged.isEmpty()) matchingSaved else matchingSaved.filterNot { it in damaged }
    }
    val counts = remember(matchingJobs, matchingSaved.size, broken.size) {
        OfflineFilter.entries.map { status ->
            when (status) {
                OfflineFilter.ALL -> matchingJobs.size + matchingSaved.size
                OfflineFilter.SAVED -> readable.size
                OfflineFilter.FAILED -> matchingJobs.count(status::includes) + broken.size
                OfflineFilter.PENDING -> matchingJobs.size
                else -> matchingJobs.count(status::includes)
            }
        }
    }
    val jobs = remember(matchingJobs, filter) {
        when (filter) {
            OfflineFilter.ALL, OfflineFilter.PENDING -> matchingJobs
            OfflineFilter.SAVED -> emptyList()
            else -> matchingJobs.filter(filter::includes)
        }
    }
    val visibleSaved = when (filter) {
        OfflineFilter.ALL -> matchingSaved
        OfflineFilter.SAVED -> readable
        OfflineFilter.FAILED -> broken
        else -> emptyList()
    }
    val repairable = remember(broken, filter) {
        if (filter == OfflineFilter.ALL || filter == OfflineFilter.FAILED)
            broken.filterNot { it.chapter.locked || it.book.sourceId == "local_novel" }
        else emptyList()
    }
    // Entering a queue-only filter never needs an archive or history index.
    val directory = rememberOfflineDirectory(visibleSaved, damaged, readable, positions, chapterProgress, filter, terms, active)
    val pending = searchingNow || visibleSaved.isNotEmpty() && directory == null
    val works = remember(jobs, directory) { offlineWorks(jobs, directory?.books.orEmpty()) }
    val reading = directory?.reading
    val awaitingWorker = remember(jobs) {
        jobs.any { it.status == NovelDownloadStatus.QUEUED } && jobs.none { it.status == NovelDownloadStatus.DOWNLOADING }
    }
    val measured = if (filter == OfflineFilter.ALL && !searching) installed else visibleSaved
    val visibleBytes = remember(measured, inventory.chapters) { measured.measuredBytes(inventory.chapters) }
    var inspection by remember(terms, filter, active) { mutableStateOf<OfflineInspection?>(null) }
    val canChangeFiles = active && !loading && inspection == null && notice != NovelDownloadQueue.QUEUE_UNAVAILABLE
    var report by remember(terms, filter, active) { mutableStateOf<String?>(null) }
    LaunchedEffect(inspection) {
        val requested = inspection ?: return@LaunchedEffect
        report = novelResult { onInspectDownloads(requested.targets) { requested.scanned.value = it } }.fold(
            onSuccess = { result ->
                inventory.refreshChapters()
                if (result.checked == 0) "所选章节已变化或正在处理，请稍后重新检查"
                else listOfNotNull(
                    "已检查 ${result.checked} 章",
                    if (result.damaged > 0) "${result.damaged} 章文件异常" else "未发现异常",
                    "${result.partial} 章旧档缺少完整校验值".takeIf { result.partial > 0 },
                    "已跳过 ${result.skipped} 章正在处理或已变化的记录".takeIf { result.skipped > 0 },
                ).joinToString(" · ")
            },
            onFailure = { "未能完成文件检查，请核对存储空间后重试" },
        )
        inspection = null
    }
    LaunchedEffect(report) {
        if (report != null) {
            delay(7_000)
            report = null
        }
    }
    val desktop = platformKind == PlatformKind.DESKTOP
    val shortLabels = LocalMangaWindow.current.width - inset * 2 < 400.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val names = if (shortLabels) remember {
        OfflineFilter.entries.map { item ->
            when (item) {
                OfflineFilter.PENDING -> "未完"
                OfflineFilter.SAVED -> "已存"
                else -> item.label
            }
        }
    } else labels
    Column(Modifier.fillMaxSize()) {
        NovelCollectionBar(names, index, { index = it }, inset, descriptions = labels,
            counts = if (pending || loading) emptyList() else counts, enabled = active, unit = "章") {
            if (visibleSaved.isNotEmpty() || inspection != null) {
                val description = if (inspection == null) "检查当前结果中 ${visibleSaved.size} 章的正文和插图" else "停止检查"
                val inspect = {
                    if (inspection == null) {
                        report = null
                        inspection = OfflineInspection(visibleSaved)
                    } else {
                        inspection = null
                        report = "已停止检查"
                    }
                }
                val canInspect = active && (inspection != null || !pending && !loading)
                if (shortLabels) MotionIconButton(inspect, Modifier.size(44.dp), enabled = canInspect, tooltip = description) {
                    Icon(if (inspection == null) Icons.Outlined.CheckCircle else Icons.Outlined.Close, description,
                        Modifier.size(20.dp))
                } else MotionTextButton(inspect, enabled = canInspect, contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.semantics { contentDescription = description }) {
                    Text(if (inspection != null) "停止检查" else "检查文件")
                }
            }
        }
        inspection?.let { OfflineInspectionProgress(it, inset) }
        val status = inventory.error ?: report
        if (status != null) Row(Modifier.fillMaxWidth().padding(horizontal = inset),
            verticalAlignment = Alignment.CenterVertically) {
            Text(status, Modifier.weight(1f).padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = if (inventory.error != null) colors.error else colors.onSurfaceVariant)
            if (inventory.error != null) MotionTextButton(inventory.refresh, enabled = active) { Text("刷新") }
            else if (broken.isNotEmpty() && filter == OfflineFilter.SAVED)
                MotionTextButton({ index = OfflineFilter.FAILED.ordinal }, enabled = active) { Text("查看异常") }
        }
        if (notice != null) Row(Modifier.fillMaxWidth().padding(horizontal = inset),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(notice, Modifier.weight(1f).padding(vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.error)
            val reload = notice == NovelDownloadQueue.QUEUE_UNAVAILABLE
            if (reload || notice == NovelDownloadQueue.SCHEDULE_FAILED && queue.any(NovelDownloadJob::isActive)) {
                MotionTextButton(onClick = onRestartDownloads, enabled = active && !loading, contentPadding = PaddingValues(6.dp)) {
                    Text(if (reload) "重新读取" else "重启队列")
                }
            }
        }
        val body = Modifier.weight(1f).fillMaxWidth()
        listPositions.SaveableStateProvider(filter.name) {
            val unfiltered = rememberLazyListState()
            val list = if (terms.isEmpty()) unfiltered else key(terms) { rememberLazyListState() }
            val originalBooks = rememberSaveable { mutableStateOf(listOf<String>()) }
            val originalVolumes = rememberSaveable { mutableStateOf(listOf<String>()) }
            var collapsed by if (searching) key(terms) { rememberSaveable { mutableStateOf(listOf<String>()) } } else originalBooks
            var closedVolumes by if (searching) key(terms) { rememberSaveable { mutableStateOf(listOf<String>()) } } else originalVolumes
            val foldedVolumes = remember(closedVolumes) { closedVolumes.toSet() }
            val folded = remember(collapsed) { collapsed.toSet() }
            var expandedImports by rememberSaveable(searching) { mutableStateOf<Boolean?>(null) }
            val showImports = expandedImports ?: (searching || works.isEmpty())
            val empty = works.isEmpty() && local.isEmpty()
            BoxWithConstraints(body.paneChange(index), contentAlignment = Alignment.Center) {
                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val compact = maxWidth - inset * 2 < 360.dp * scale
                val wide = maxWidth - inset * 2 >= 560.dp * scale
                val tight = maxWidth - inset * 2 < 285.dp * scale
                when {
                    pending -> if (rememberDelayedBusy(true)) QuietLoading(
                        if (searchingNow) "正在查找下载记录" else "正在整理离线目录") else Unit
                    empty && loading -> QuietLoading("正在恢复下载队列")
                    empty && filter == OfflineFilter.ALL && inventory.imports == null && inventory.error == null ->
                        if (rememberDelayedBusy(true)) QuietLoading("正在读取本地导入") else Unit
                    empty && searching && (counts.first() > 0 || !imports.isNullOrEmpty()) -> EmptyMessage(
                        "「${filter.label}」中没有匹配章节", "其他下载或本地导入中还有匹配结果。",
                        "查看全部结果") { index = 0 }
                    empty && searching -> NovelNoMatches(clear)
                    empty && filter != OfflineFilter.ALL -> EmptyMessage(
                        "暂无${filter.label}的章节", "可在全部下载中查看其他状态。", "查看全部") { index = 0 }
                    empty -> EmptyMessage("还没有离线章节", if (platformKind == PlatformKind.IOS)
                        "可在作品目录里选择章节下载。" else "可在目录里下载章节，或用上方的导入按钮从本机、网盘添加 TXT 和 EPUB。")
                    else -> {
                        val allFolded = remember(works, folded) { works.all { it.key in folded } }
                        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(
                            start = inset, end = inset, bottom = 28.dp)) {
                            if (works.isNotEmpty()) item("overview", contentType = "overview") {
                                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val size = visibleBytes?.takeIf { measured.isNotEmpty() }?.let { " · ${storageBytes(it)}" }.orEmpty()
                                    OfflineQueueCaption("${works.size} 部 · ${jobs.size + visibleSaved.size} 章$size",
                                        Modifier.weight(1f), active && awaitingWorker)
                                    if (jobs.size > 1) OfflineCommands(jobs, terms, backdrop, active, tight, onChangeDownloads)
                                    if (works.size > 1) {
                                        val label = if (allFolded) "展开全部" else "收起全部"
                                        OfflineAction(if (allFolded) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                                            label) {
                                            if (allFolded) closedVolumes = emptyList()
                                            collapsed = if (allFolded) emptyList() else works.map { it.key }
                                        }
                                    }
                                }
                            }
                            if (repairable.isNotEmpty()) item("repair", contentType = "repair") {
                                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (compact) "${repairable.size} 章文件异常" else "${repairable.size} 章的正文或插图不完整", Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall, color = colors.error)
                                    MotionTextButton(onClick = { onRepairDownloads(repairable) },
                                        modifier = Modifier.semantics { contentDescription = "联网补下匹配的 ${repairable.size} 章" },
                                        contentPadding = PaddingValues(horizontal = 6.dp),
                                        enabled = canChangeFiles) {
                                        Text(if (compact) "联网补下" else "联网补下 ${repairable.size} 章")
                                    }
                                }
                            }
                            novelImportRows(local, showImports, tight, highlight, positions,
                                shelf = savedLocal, onRestoreShelf = onRestoreShelf.takeIf { active },
                                onRepairLocal = onRepairLocal,
                                toggle = { expandedImports = !showImports }, onOpenBook = onOpenBook, onResume = onResume)
                            for (work in works) {
                                val id = "${work.key.length}:${work.key}"
                                val expanded = work.key !in folded
                                val resume = reading?.resume?.get(work.book.key)
                                val point = resume?.let { reading?.position(it) }
                                item("book/$id", contentType = "book") {
                                    OfflineWorkHeader(work, sourceLabel(work.book.sourceId), expanded, wide, tight,
                                        point = point,
                                        onBook = { onOpenBook(work.book) },
                                        onResume = resume?.let { entry -> { onOpenDownload(entry, point) } },
                                        onToggle = { collapsed = if (expanded) collapsed + work.key else collapsed - work.key })
                                }
                                if (!expanded) continue
                                items(work.jobs, key = { "task/$id/${it.volumeId.length}:${it.volumeId}${it.chapter.id}" },
                                    contentType = { "task" }) { job ->
                                    OfflineTask(job, work.volumeLabels.getValue(job.volumeId), compact, highlight,
                                        { onOpenBook(job.book) }, onChangeDownloads)
                                }
                                for (volume in work.volumes) {
                                    val title = work.volumeLabels.getValue(volume.id).ifBlank { "离线章节" }
                                    val volumeKey = "volume/$id/" + volume.id
                                    val closed = volumeKey in foldedVolumes
                                    item(volumeKey, contentType = "volume") {
                                        val size = remember(volume, inventory.chapters) { volume.entries.measuredBytes(inventory.chapters) }
                                        OfflineVolumeHeader(title, volume.entries.size, size, highlight, closed,
                                            point?.volumeId == volume.id, compact, canChangeFiles,
                                            toggle = { closedVolumes = if (closed) closedVolumes - volumeKey else closedVolumes + volumeKey },
                                            remove = { onRemoveDownload(NovelOfflineRemoval(volume.entries, size, damaged, title,
                                                filtered = searching || filter != OfflineFilter.ALL)) })
                                    }
                                    if (closed) continue
                                    items(volume.entries, key = { "saved/$id/${volume.id.length}:${volume.id}${it.chapter.id}" },
                                        contentType = { "saved" }) { entry ->
                                        val cursor = reading?.position(entry)
                                        val primary = resume === entry
                                        val brokenFile = entry in damaged
                                        val size = inventory.chapters[entry.generation]
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            val label = when {
                                                brokenFile -> "打开作品目录"
                                                cursor != null -> "从${cursor.paragraphPosition()}继续阅读"
                                                else -> "阅读离线章节"
                                            }
                                            Column(Modifier.weight(1f).heightIn(min = 48.dp).novelAction(label) {
                                                if (brokenFile) onOpenBook(entry.book) else onOpenDownload(entry, cursor)
                                            }.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
                                                Text(searchMatchText(entry.chapter.title, highlight, colors.primary),
                                                    style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                                                    color = if (primary) colors.primary else colors.onSurface,
                                                    overflow = TextOverflow.Ellipsis)
                                                val state = when {
                                                    brokenFile -> "离线文件不完整"
                                                    cursor == null -> "已下载"
                                                    primary -> "离线续读 · ${cursor.paragraphPosition()}"
                                                    else -> "上次读至 · ${cursor.paragraphPosition()}"
                                                }
                                                Text(state + size?.let { " · ${storageBytes(it)}" }.orEmpty(),
                                                    color = if (brokenFile) colors.error else if (primary) colors.primary else colors.onSurfaceVariant,
                                                    style = MaterialTheme.typography.labelSmall)
                                            }
                                            if (brokenFile && !entry.chapter.locked && entry.book.sourceId != "local_novel")
                                                OfflineAction(Icons.Outlined.Refresh, "联网补下本章", "联网补下${entry.chapter.title}",
                                                    enabled = canChangeFiles) { onRepairDownloads(listOf(entry)) }
                                            OfflineAction(Icons.Outlined.DeleteOutline, "删除离线章节", "删除$title · ${entry.chapter.title}的离线文件",
                                                enabled = canChangeFiles) {
                                                onRemoveDownload(NovelOfflineRemoval(listOf(entry), size, damaged, title))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (desktop) DesktopVerticalScrollbar(list,
                            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineVolumeHeader(
    title: String, count: Int, bytes: Long?, highlight: String, closed: Boolean,
    containsPoint: Boolean, compact: Boolean, canRemove: Boolean, toggle: () -> Unit, remove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 48.dp)
            .novelAction(if (closed) "展开分卷" else "收起分卷", toggle)
            .semantics {
                heading()
                stateDescription = if (closed) "已收起" else "已展开"
            }.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(if (closed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            val summary = "$count 章" + bytes?.let { " · ${storageBytes(it)}" }.orEmpty()
            Column(Modifier.weight(1f)) {
                Text(searchMatchText(title, highlight, colors.primary), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
                    color = colors.primary)
                if (compact) Text(summary, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            if (containsPoint) Icon(Icons.AutoMirrored.Outlined.MenuBook, "读到这卷", Modifier.size(16.dp), tint = colors.primary)
            if (!compact) Text(summary, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
        if (count > 1) {
            val label = "清理《$title》中的 $count 章"
            if (compact) OfflineAction(Icons.Outlined.CleaningServices, "清理 $count 章", label, enabled = canRemove, action = remove)
            else MotionTextButton(onClick = remove, enabled = canRemove, contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.semantics { contentDescription = label }) {
                Text("清理 $count 章")
            }
        }
    }
}

@Composable
private fun OfflineCommands(
    jobs: List<NovelDownloadJob>, terms: List<String>, backdrop: HazeState, enabled: Boolean, tight: Boolean,
    change: NovelDownloadAction,
) {
    val trigger = remember { FocusRequester() }
    var captured by remember(enabled, terms) { mutableStateOf<List<NovelDownloadJob>?>(null) }
    Box {
        MotionTextButton(
            onClick = { captured = if (captured == null) jobs else null }, enabled = enabled,
            modifier = Modifier.heightIn(min = 44.dp).focusRequester(trigger)
                .semantics { stateDescription = if (captured == null) "已收起" else "已展开" },
            contentPadding = PaddingValues(horizontal = 6.dp),
        ) {
            if (!tight) {
                Text("批量")
                Spacer(Modifier.width(4.dp))
            }
            Icon(Icons.Outlined.MoreHoriz, "管理当前筛选的下载", Modifier.size(18.dp))
        }
        val targets = captured
        var confirming by remember(targets) { mutableStateOf(false) }
        val now = rememberNovelRetryCutoff(targets) { cutoff ->
            targets?.asSequence()?.mapNotNull { it.retryAt }?.filter { it > cutoff }?.minOrNull()
        }
        val actions = remember(targets, change, confirming, now) {
            // Keep the exact targets even as other chapters finish behind the menu.
            buildList<ActionMenuEntry> {
                if (targets == null) return@buildList
                if (confirming) {
                    add(ActionMenuEntry("保留任务", keepOpen = true) { confirming = false })
                    add(ActionMenuEntry("确认移除 ${targets.size} 个任务", destructive = true) {
                        change(NovelDownloadCommand.REMOVE, targets)
                    })
                    return@buildList
                }
                val running = targets.filter(NovelDownloadJob::isActive)
                val paused = targets.filter { it.status == NovelDownloadStatus.PAUSED }
                val failed = targets.filter { it.retryable(now) }
                val waiting = targets.count { (it.retryAt ?: 0L) > now }
                if (running.isNotEmpty()) add(ActionMenuEntry("暂停 ${running.size} 章", icon = Icons.Outlined.Pause) {
                    change(NovelDownloadCommand.PAUSE, running)
                })
                if (paused.isNotEmpty()) add(ActionMenuEntry("继续 ${paused.size} 章", icon = Icons.Outlined.PlayArrow) {
                    change(NovelDownloadCommand.RESUME, paused)
                })
                if (failed.isNotEmpty()) add(ActionMenuEntry("重试失败的 ${failed.size} 章", icon = Icons.Outlined.Refresh) {
                    change(NovelDownloadCommand.RETRY, failed)
                })
                if (waiting > 0) add(ActionMenuEntry("$waiting 章仍在等待来源", enabled = false) {})
                add(ActionMenuEntry("移除任务 · 保留已下载文件", icon = Icons.Outlined.Close,
                    destructive = true, keepOpen = true) { confirming = true })
            }
        }
        NovelActionMenu(trigger, visible = targets != null, enabled = enabled, actions = actions, backdrop = backdrop,
            onDismiss = { captured = null })
    }
}

@Composable
private fun OfflineWorkHeader(
    work: OfflineWork, source: String, expanded: Boolean, wide: Boolean, tight: Boolean,
    point: NovelCheckpoint?,
    onBook: () -> Unit, onResume: (() -> Unit)?, onToggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val book = work.book
    val coverWidth = if (wide) 54.dp else 44.dp
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)
        .background(colors.primary.copy(alpha = .065f), RoundedCornerShape(16.dp))
        .padding(end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).novelAction("打开作品目录", onBook).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!tight) NovelCover(book, Modifier.size(coverWidth, coverWidth * 1.5f).mangaCoverCard(7.dp, 3.dp),
                miniature = true, cacheOnly = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(book.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = if (wide) 2 else 3, overflow = TextOverflow.Ellipsis)
                Text(source, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                Text(work.summary, style = MaterialTheme.typography.labelMedium,
                    color = if (work.failures + work.damaged > 0) colors.error else colors.primary)
                if (point != null) Text("离线续读 · " + point.chapterPosition(),
                    style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
            }
        }
        if (onResume != null) {
            if (wide) MotionTextButton(onResume) { Text("继续阅读") }
            else OfflineAction(Icons.AutoMirrored.Outlined.MenuBook, "继续阅读${book.title}", action = onResume)
        }
        val state = if (expanded) "已展开" else "已收起"
        MotionIconButton(onClick = onToggle, modifier = Modifier.size(44.dp).semantics { stateDescription = state },
            tooltip = if (expanded) "收起章节" else "展开章节") {
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                if (expanded) "收起章节" else "展开章节", Modifier.size(20.dp))
        }
    }
}

@Composable
private fun OfflineTask(
    job: NovelDownloadJob, volume: String, compact: Boolean, highlight: String, onBook: () -> Unit, change: NovelDownloadAction,
) {
    val colors = MaterialTheme.colorScheme
    val waiting = rememberNovelRetryTime(job.retryAt)
    val status = when (job.status) {
        NovelDownloadStatus.QUEUED -> job.waiting ?: "排队中"
        NovelDownloadStatus.DOWNLOADING -> job.stage?.collectAsState()?.value ?: "正在下载"
        NovelDownloadStatus.PAUSED -> "已暂停"
        NovelDownloadStatus.FAILED -> when {
            waiting == null -> job.error?.takeIf(String::isNotBlank) ?: "下载失败"
            job.issue == NovelTransferIssue.HELD -> "同源暂停，本章未请求 · $waiting 后可重试"
            job.issue == NovelTransferIssue.DENIED -> "请核对权限 · $waiting 后可重试"
            else -> "来源受限 · $waiting 后可重试"
        }
    }
    val failed = job.status == NovelDownloadStatus.FAILED
    val label = when {
        failed -> "重试"
        job.isActive -> "暂停"
        else -> "继续"
    }
    val operate = {
        val command = when {
            failed -> NovelDownloadCommand.RETRY
            job.isActive -> NovelDownloadCommand.PAUSE
            else -> NovelDownloadCommand.RESUME
        }
        change(command, listOf(job))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).heightIn(min = 48.dp).novelAction("打开作品目录", onBook)
            .padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(searchMatchText(job.chapter.title, highlight, colors.primary), style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                overflow = TextOverflow.Ellipsis)
            if (volume.isNotBlank()) {
                Text(searchMatchText(volume, highlight, colors.primary), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(status, style = MaterialTheme.typography.labelMedium,
                color = when {
                    failed -> colors.error
                    job.status == NovelDownloadStatus.DOWNLOADING -> colors.primary
                    else -> colors.onSurfaceVariant
                })
        }
        val subject = listOf(volume, job.chapter.title).filter(String::isNotBlank).joinToString(" · ")
        if (job.issue != NovelTransferIssue.CONFLICT) {
            if (compact) OfflineAction(when {
                failed -> Icons.Outlined.Refresh
                job.isActive -> Icons.Outlined.Pause
                else -> Icons.Outlined.PlayArrow
            }, label + "下载", "${label}下载 $subject", enabled = waiting == null, action = operate)
            else MotionTextButton(operate, enabled = waiting == null, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(label) }
        }
        val remove = if (failed) "移除失败记录" else "取消下载"
        OfflineAction(if (failed) Icons.Outlined.DeleteOutline else Icons.Outlined.Close, remove, "$remove $subject") {
            change(NovelDownloadCommand.REMOVE, listOf(job))
        }
    }
}

@Composable
private fun OfflineAction(
    icon: ImageVector, label: String, description: String = label, enabled: Boolean = true, action: () -> Unit,
) {
    MotionIconButton(onClick = action, enabled = enabled, modifier = Modifier.size(44.dp), tooltip = label) {
        Icon(icon, description, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
