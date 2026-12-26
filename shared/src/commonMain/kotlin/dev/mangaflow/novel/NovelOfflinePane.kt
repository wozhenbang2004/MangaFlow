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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.paneChange
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.rememberReadingMatches
import dev.mangaflow.ui.searchMatchText

private enum class OfflineFilter(val label: String) {
    ALL("全部"), PENDING("未完成"), SAVED("已下载"), PAUSED("暂停"), FAILED("失败"), ACTIVE("进行中");

    fun includes(job: NovelDownloadJob): Boolean = when (this) {
        ALL, PENDING -> true
        SAVED -> false
        PAUSED -> job.status == NovelDownloadStatus.PAUSED
        FAILED -> job.status == NovelDownloadStatus.FAILED
        ACTIVE -> job.isActive
    }
}

private data class OfflineSearchRow(
    val book: NovelBook, val chapter: NovelChapter, val volume: String?,
) {
    val key = NovelChapterKey(book.key, chapter.id)
}

@Composable
private fun rememberOfflineHits(
    queue: List<NovelDownloadJob>, saved: List<NovelDownload>, terms: List<String>, sourceLabel: (String) -> String,
): Set<NovelChapterKey>? {
    // Status and insertion order are not search fields. Keep the same text index
    // through a pause, retry or move from queue to archive, including pinyin queries.
    val records = remember(queue, saved) {
        buildMap {
            saved.forEach { item ->
                val row = OfflineSearchRow(item.book, item.chapter, item.order?.volumeTitle)
                put(row.key, row)
            }
            queue.forEach { item ->
                val row = OfflineSearchRow(item.book, item.chapter, item.order?.volumeTitle)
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
    val id: String, val title: String?, val entries: List<NovelDownload>,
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
            val point = last?.takeIf { it.location == id } ?: chapters[id] ?: continue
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
    val summary = listOfNotNull(
        "进行中 $active".takeIf { active > 0 },
        "暂停 ${jobs.size - failures - active}".takeIf { jobs.size > failures + active },
        "失败 $failures".takeIf { failures > 0 },
        "已下载 $saved 章".takeIf { saved > 0 },
    ).joinToString(" · ")
}

// Sorting archives is independent of a pause, retry or other task-state transition.
private fun offlineArchiveIndex(saved: List<NovelDownload>): Map<NovelBookKey, List<OfflineVolume>> =
    saved.groupBy { it.book.key }.mapValues { (_, chapters) ->
        val byId = chapters.associateBy { it.volumeId to it.chapter.id }
        chapters.offlineVolumes().map { volume ->
            val entries = volume.chapters.map { byId.getValue(volume.id to it.id) }
            val title = entries.firstNotNullOfOrNull { it.order?.volumeTitle?.takeIf(String::isNotBlank) }
            OfflineVolume(volume.id, title, entries)
        }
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
    onOpenDownload: (NovelDownload, NovelCheckpoint?) -> Unit,
    onRemoveDownload: (NovelDownload) -> Unit,
    onChangeDownloads: NovelDownloadAction,
    onRestartDownloads: () -> Unit,
    backdrop: HazeState,
    active: Boolean,
) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val filter = OfflineFilter.entries[index]
    val labels = remember { OfflineFilter.entries.map { it.label } }
    val highlight = remember(terms) { terms.joinToString(" ") }
    val listPositions = rememberSaveableStateHolder()
    val colors = MaterialTheme.colorScheme
    // A queued repair may still have an old unreadable archive in the index.
    // Keep its transfer controls until the queue relinquishes this chapter.
    val queue = remember(downloads) { downloads.values.toList() }
    val available = remember(saved, downloads.keys) {
        if (downloads.isEmpty()) saved else saved.filterNot {
            NovelChapterKey(it.book.key, it.chapter.id) in downloads
        }
    }
    val searching = terms.isNotEmpty()
    val hits = if (searching) rememberOfflineHits(queue, available, terms, sourceLabel) else null
    val pending = searching && hits == null
    // Apply the search to all statuses before narrowing. Actions use these live
    // job objects, never the records captured by the asynchronous text index.
    val matchingJobs = remember(queue, hits, searching) {
        if (searching) queue.filter { hits?.contains(it.key) == true } else queue
    }
    val matchingSaved = remember(available, hits, searching) {
        if (searching) available.filter { hits?.contains(NovelChapterKey(it.book.key, it.chapter.id)) == true } else available
    }
    val counts = remember(matchingJobs, matchingSaved.size) {
        OfflineFilter.entries.map { status ->
            when (status) {
                OfflineFilter.ALL -> matchingJobs.size + matchingSaved.size
                OfflineFilter.SAVED -> matchingSaved.size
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
    val visibleSaved = if (filter == OfflineFilter.ALL || filter == OfflineFilter.SAVED) matchingSaved else emptyList()
    // Entering a queue-only filter never needs an archive or history index.
    // Keep the built indexes on a round trip between active and saved.
    val archives = remember(matchingSaved) { lazy { offlineArchiveIndex(matchingSaved) } }
    val works = remember(jobs, archives, visibleSaved.isEmpty()) {
        offlineWorks(jobs, if (visibleSaved.isEmpty()) emptyMap() else archives.value)
    }
    val chapters = remember(chapterProgress) { lazy { chapterProgress.associateBy { it.location } } }
    val cursors = remember(matchingSaved, positions, chapters) {
        lazy { OfflineReading(matchingSaved, positions, chapters.value) }
    }
    val reading = if (visibleSaved.isEmpty()) null else cursors.value
    val desktop = platformKind == PlatformKind.DESKTOP
    Column(Modifier.fillMaxSize()) {
        NovelCollectionBar(labels, index, { index = it }, inset,
            counts = if (pending || loading) emptyList() else counts, enabled = active, unit = "章")
        if (notice != null) Row(Modifier.fillMaxWidth().padding(horizontal = inset),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(notice, Modifier.weight(1f).padding(vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.error)
            if (notice == NovelDownloadQueue.SCHEDULE_FAILED && queue.any(NovelDownloadJob::isActive)) {
                MotionTextButton(onClick = onRestartDownloads, enabled = active, contentPadding = PaddingValues(6.dp)) {
                    Text("重启队列")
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
            BoxWithConstraints(body.paneChange(index), contentAlignment = Alignment.Center) {
                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val compact = maxWidth - inset * 2 < 360.dp * scale
                val wide = maxWidth - inset * 2 >= 560.dp * scale
                val tight = maxWidth - inset * 2 < 285.dp * scale
                when {
                    pending -> if (rememberDelayedBusy(true)) QuietLoading("正在查找下载记录") else Unit
                    works.isEmpty() && loading -> QuietLoading("正在恢复下载队列")
                    works.isEmpty() && searching && counts.first() > 0 -> EmptyMessage(
                        "「${filter.label}」中没有匹配章节", "其他状态还有 ${counts.first()} 章匹配当前查找。",
                        "查看全部结果") { index = 0 }
                    works.isEmpty() && searching -> NovelNoMatches(clear)
                    works.isEmpty() && filter != OfflineFilter.ALL -> EmptyMessage(
                        "暂无${filter.label}的章节", "可在全部下载中查看其他状态。", "查看全部") { index = 0 }
                    works.isEmpty() -> EmptyMessage("还没有离线章节", "在作品目录里选择章节下载，也可一次下载整卷。")
                    else -> {
                        val allFolded = remember(works, folded) { works.all { it.key in folded } }
                        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(
                            start = inset, end = inset, bottom = 28.dp)) {
                            item("overview", contentType = "overview") {
                                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("${works.size} 部 · ${jobs.size + visibleSaved.size} 章", Modifier.weight(1f),
                                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                    if (jobs.size > 1) OfflineCommands(jobs, backdrop, active, onChangeDownloads)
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
                                items(work.jobs, key = { "task/$id/" + it.chapter.id }, contentType = { "task" }) { job ->
                                    OfflineTask(job, compact, highlight, { onOpenBook(job.book) }, onChangeDownloads)
                                }
                                for (volume in work.volumes) {
                                    val title = volume.title
                                    val volumeKey = "volume/$id/" + volume.id
                                    val closed = title != null && volumeKey in foldedVolumes
                                    if (title != null) item(volumeKey, contentType = "volume") {
                                        val label = if (closed) "展开分卷" else "收起分卷"
                                        val containsPoint = point?.volumeId == volume.id
                                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                            .novelAction(label) {
                                                closedVolumes = if (closed) closedVolumes - volumeKey else closedVolumes + volumeKey
                                            }.semantics {
                                                heading()
                                                stateDescription = if (closed) "已收起" else "已展开"
                                            }.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Icon(if (closed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                                                null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                                            Text(searchMatchText(title, highlight, colors.primary), Modifier.weight(1f), maxLines = 2,
                                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
                                                color = colors.primary)
                                            if (containsPoint) Icon(Icons.AutoMirrored.Outlined.MenuBook, "读到这卷",
                                                Modifier.size(16.dp), tint = colors.primary)
                                            Text("${volume.entries.size} 章", style = MaterialTheme.typography.labelMedium,
                                                color = colors.onSurfaceVariant)
                                        }
                                    }
                                    if (closed) continue
                                    items(volume.entries, key = { "saved/$id/${volume.id.length}:${volume.id}${it.chapter.id}" },
                                        contentType = { "saved" }) { entry ->
                                        val cursor = reading?.position(entry)
                                        val primary = resume === entry
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            val label = if (cursor != null) "从章内位置 ${cursor.blockIndex + 1L} 继续阅读" else "阅读离线章节"
                                            Column(Modifier.weight(1f).heightIn(min = 48.dp).novelAction(label) {
                                                onOpenDownload(entry, cursor)
                                            }.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
                                                Text(searchMatchText(entry.chapter.title, highlight, colors.primary),
                                                    style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                                                    color = if (primary) colors.primary else colors.onSurface,
                                                    overflow = TextOverflow.Ellipsis)
                                                Text(when {
                                                    cursor == null -> "已下载"
                                                    primary -> "离线续读 · 章内位置 ${cursor.blockIndex + 1L}"
                                                    else -> "上次读至 · 章内位置 ${cursor.blockIndex + 1L}"
                                                }, color = if (primary) colors.primary else colors.onSurfaceVariant,
                                                    style = MaterialTheme.typography.labelSmall)
                                            }
                                            OfflineAction(Icons.Outlined.DeleteOutline, "删除离线章节") { onRemoveDownload(entry) }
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
private fun OfflineCommands(
    jobs: List<NovelDownloadJob>, backdrop: HazeState, enabled: Boolean, change: NovelDownloadAction,
) {
    val trigger = remember { FocusRequester() }
    var captured by remember(enabled) { mutableStateOf<List<NovelDownloadJob>?>(null) }
    var restore by remember { mutableStateOf(false) }
    var present by remember { mutableStateOf(false) }
    LaunchedEffect(restore, present) {
        if (restore && !present) {
            if (enabled && captured == null) trigger.requestFocus()
            restore = false
        }
    }
    Box {
        MotionTextButton(
            onClick = { captured = if (captured == null) jobs else null }, enabled = enabled,
            modifier = Modifier.heightIn(min = 44.dp).focusRequester(trigger)
                .semantics { stateDescription = if (captured == null) "已收起" else "已展开" },
            contentPadding = PaddingValues(horizontal = 6.dp),
        ) {
            Text("批量")
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Outlined.MoreHoriz, "管理当前筛选的下载", Modifier.size(18.dp))
        }
        val targets = captured
        val actions = remember(targets, change) {
            // Keep the exact targets even as other chapters finish behind the menu.
            buildList<ActionMenuEntry> {
                if (targets == null) return@buildList
                val running = targets.filter(NovelDownloadJob::isActive)
                val paused = targets.filter { it.status == NovelDownloadStatus.PAUSED }
                val failed = targets.filter { it.status == NovelDownloadStatus.FAILED }
                if (running.isNotEmpty()) add(ActionMenuEntry("暂停 ${running.size} 章", icon = Icons.Outlined.Pause) {
                    change(NovelDownloadCommand.PAUSE, running)
                })
                if (paused.isNotEmpty()) add(ActionMenuEntry("继续 ${paused.size} 章", icon = Icons.Outlined.PlayArrow) {
                    change(NovelDownloadCommand.RESUME, paused)
                })
                if (failed.isNotEmpty()) add(ActionMenuEntry("重试失败的 ${failed.size} 章", icon = Icons.Outlined.Refresh) {
                    change(NovelDownloadCommand.RETRY, failed)
                })
            }
        }
        AnchoredActionMenu(visible = targets != null && enabled, actions = actions, backdrop = backdrop,
            onDismiss = { captured = null }, onPresenceChange = { present = it },
            onKeyboardDismiss = { captured = null; restore = true })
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
            if (!tight) NovelCover(book, Modifier.size(coverWidth, coverWidth * 1.5f).mangaCoverCard(7.dp, 3.dp), miniature = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(book.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = if (wide) 2 else 3, overflow = TextOverflow.Ellipsis)
                Text(source, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                Text(work.summary, style = MaterialTheme.typography.labelMedium,
                    color = if (work.failures > 0) colors.error else colors.primary)
                if (point != null) Text("离线续读 · " + novelChapterLocation(point.chapter, point.blockIndex),
                    style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
            }
        }
        if (onResume != null) {
            if (wide) MotionTextButton(onResume) { Text("继续阅读") }
            else OfflineAction(Icons.AutoMirrored.Outlined.MenuBook, "继续阅读${book.title}", onResume)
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
    job: NovelDownloadJob, compact: Boolean, highlight: String, onBook: () -> Unit, change: NovelDownloadAction,
) {
    val colors = MaterialTheme.colorScheme
    val status = when (job.status) {
        NovelDownloadStatus.QUEUED -> "排队中"
        NovelDownloadStatus.DOWNLOADING -> "正在下载"
        NovelDownloadStatus.PAUSED -> "已暂停"
        NovelDownloadStatus.FAILED -> job.error?.takeIf(String::isNotBlank) ?: "下载失败"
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
            Text(status, style = MaterialTheme.typography.labelMedium,
                color = when {
                    failed -> colors.error
                    job.status == NovelDownloadStatus.DOWNLOADING -> colors.primary
                    else -> colors.onSurfaceVariant
                })
        }
        if (compact) OfflineAction(when {
            failed -> Icons.Outlined.Refresh
            job.isActive -> Icons.Outlined.Pause
            else -> Icons.Outlined.PlayArrow
        }, label + "下载", operate)
        else MotionTextButton(operate, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(label) }
        OfflineAction(if (failed) Icons.Outlined.DeleteOutline else Icons.Outlined.Close,
            if (failed) "移除失败记录" else "取消下载") { change(NovelDownloadCommand.REMOVE, listOf(job)) }
    }
}

@Composable
private fun OfflineAction(icon: ImageVector, label: String, action: () -> Unit) {
    MotionIconButton(onClick = action, modifier = Modifier.size(44.dp), tooltip = label) {
        Icon(icon, label, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
