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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.paneChange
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

private data class OfflineVolume(
    val id: String, val title: String?, val entries: List<NovelDownload>,
)

private data class OfflineWork(
    val book: NovelBook, val jobs: List<NovelDownloadJob>, val volumes: List<OfflineVolume>,
    val saved: Int, val failures: Int, val active: Int,
) {
    val key = book.key.homeResumeKey()
    val summary = listOfNotNull(
        "$active 项进行中".takeIf { active > 0 },
        "${jobs.size - failures - active} 项暂停".takeIf { jobs.size > failures + active },
        "$failures 项失败".takeIf { failures > 0 },
        "$saved 章已下载".takeIf { saved > 0 },
    ).joinToString(" · ")
}

// Sorting archives is independent of a pause, retry or other task-state transition.
private fun offlineArchiveIndex(saved: List<NovelDownload>): Map<NovelBookKey, List<OfflineVolume>> =
    saved.groupBy { it.book.key }.mapValues { (_, chapters) ->
        val byId = chapters.associateBy { it.chapter.id }
        chapters.offlineVolumes().map { volume ->
            val entries = volume.chapters.map { byId.getValue(it.id) }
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
    sourceLabel: (String) -> String,
    terms: List<String>,
    inset: Dp,
    clear: () -> Unit,
    onOpenBook: (NovelBook) -> Unit,
    onResume: (NovelCheckpoint) -> Unit,
    onOpenDownload: (NovelDownload) -> Unit,
    onRemoveDownload: (NovelDownload) -> Unit,
    onResumeDownload: (NovelDownloadJob) -> Unit,
    onRetryFailures: (List<NovelDownloadJob>) -> Unit,
    onPauseDownload: (NovelDownloadJob) -> Unit,
    onDismissFailure: (NovelDownloadJob) -> Unit,
    onCancelDownload: (NovelDownloadJob) -> Unit,
) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val filter = OfflineFilter.entries[index]
    val labels = remember { OfflineFilter.entries.map { it.label } }
    val highlight = remember(terms) { terms.joinToString(" ") }
    val listPositions = rememberSaveableStateHolder()
    val colors = MaterialTheme.colorScheme
    // A changing task status never invalidates the archive's search index.
    val queue = remember(downloads) { downloads.values.toList() }
    val showSaved = filter == OfflineFilter.ALL || filter == OfflineFilter.SAVED
    val foundJobs = rememberReadingMatches(if (filter == OfflineFilter.SAVED) emptyList() else queue, terms, keepPrevious = false) {
        it.book.searchFields(sourceLabel(it.book.sourceId), it.chapter) + "\n" + it.order?.volumeTitle.orEmpty()
    }
    val foundBooks = rememberReadingMatches(if (showSaved) saved else emptyList(), terms, keepPrevious = false) {
        it.book.searchFields(sourceLabel(it.book.sourceId), it.chapter) + "\n" + it.order?.volumeTitle.orEmpty()
    }
    val jobs = remember(foundJobs, filter) { foundJobs.orEmpty().filter(filter::includes) }
    val failures = remember(jobs) { jobs.filter { it.status == NovelDownloadStatus.FAILED } }
    val pending = foundJobs == null || foundBooks == null
    val visibleSaved = foundBooks.orEmpty()
    val archives = remember(visibleSaved) { offlineArchiveIndex(visibleSaved) }
    val works = remember(jobs, archives) { offlineWorks(jobs, archives) }
    val desktop = platformKind == PlatformKind.DESKTOP
    Column(Modifier.fillMaxSize()) {
        NovelCollectionBar(labels, index, { index = it }, inset)
        if (notice != null) Text(notice, Modifier.padding(horizontal = inset, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = colors.error)
        val body = Modifier.weight(1f).fillMaxWidth()
        listPositions.SaveableStateProvider(filter.name) {
            val unfiltered = rememberLazyListState()
            val list = if (terms.isEmpty()) unfiltered else key(terms) { rememberLazyListState() }
            var collapsed by rememberSaveable(terms) { mutableStateOf(listOf<String>()) }
            var closedVolumes by rememberSaveable(terms) { mutableStateOf(listOf<String>()) }
            val foldedVolumes = remember(closedVolumes) { closedVolumes.toSet() }
            val folded = remember(collapsed) { collapsed.toSet() }
            BoxWithConstraints(body.paneChange(index), contentAlignment = Alignment.Center) {
                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val compact = maxWidth - inset * 2 < 360.dp * scale
                val wide = maxWidth - inset * 2 >= 560.dp * scale
                when {
                    pending -> QuietLoading("正在查找下载记录")
                    works.isEmpty() && loading -> QuietLoading("正在恢复下载队列")
                    works.isEmpty() && terms.isNotEmpty() -> NovelNoMatches(clear)
                    works.isEmpty() && filter != OfflineFilter.ALL -> EmptyMessage(
                        "暂无${filter.label}的章节", "可在全部下载中查看其他状态。", "查看全部") { index = 0 }
                    works.isEmpty() -> EmptyMessage("还没有离线章节", "在作品目录里选择章节下载，也可一次下载整卷。")
                    else -> {
                        val allFolded = works.all { it.key in folded }
                        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(
                            start = inset, end = inset, bottom = 28.dp)) {
                            item("overview", contentType = "overview") {
                                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("${works.size} 部 · ${jobs.size + visibleSaved.size} 项", Modifier.weight(1f),
                                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                    if (failures.size > 1) MotionTextButton(onClick = { onRetryFailures(failures) },
                                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                                        Text("重试 ${failures.size} 项", color = colors.error)
                                    }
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
                                val point = positions[work.book.key]
                                item("book/$id", contentType = "book") {
                                    val resume = point?.takeIf { last -> work.volumes.any { volume ->
                                        volume.id == last.volumeId && volume.entries.any { it.chapter.id == last.chapter.id }
                                    } }
                                    OfflineWorkHeader(work, sourceLabel(work.book.sourceId), expanded, wide,
                                        onBook = { onOpenBook(work.book) },
                                        onResume = resume?.let { savedPoint -> { onResume(savedPoint) } },
                                        onToggle = { collapsed = if (expanded) collapsed + work.key else collapsed - work.key })
                                }
                                if (!expanded) continue
                                items(work.jobs, key = { "task/$id/" + it.chapter.id }, contentType = { "task" }) { job ->
                                    OfflineTask(job, compact, highlight, { onOpenBook(job.book) },
                                        { onResumeDownload(job) }, { onPauseDownload(job) },
                                        { onDismissFailure(job) }, { onCancelDownload(job) })
                                }
                                for (volume in work.volumes) {
                                    val title = volume.title
                                    val volumeKey = "volume/$id/" + volume.id
                                    val closed = title != null && volumeKey in foldedVolumes
                                    if (title != null) item(volumeKey, contentType = "volume") {
                                        val label = if (closed) "展开分卷" else "收起分卷"
                                        val containsPoint = point != null && point.volumeId == volume.id &&
                                            volume.entries.any { it.chapter.id == point.chapter.id }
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
                                    items(volume.entries, key = { "saved/$id/" + it.chapter.id }, contentType = { "saved" }) { entry ->
                                        val resume = point?.takeIf { it.volumeId == entry.volumeId && it.chapter.id == entry.chapter.id }
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            val label = if (resume != null) "继续阅读" else "阅读离线章节"
                                            Column(Modifier.weight(1f).heightIn(min = 48.dp).novelAction(label) {
                                                if (resume != null) onResume(resume) else onOpenDownload(entry)
                                            }.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
                                                Text(searchMatchText(entry.chapter.title, highlight, colors.primary),
                                                    style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                                                    color = if (resume != null) colors.primary else colors.onSurface,
                                                    overflow = TextOverflow.Ellipsis)
                                                Text(if (resume == null) "已下载" else "续读 · 章内位置 ${resume.blockIndex + 1L}",
                                                    color = if (resume == null) colors.onSurfaceVariant else colors.primary,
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
private fun OfflineWorkHeader(
    work: OfflineWork, source: String, expanded: Boolean, wide: Boolean,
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
            NovelCover(book, Modifier.size(coverWidth, coverWidth * 1.5f).mangaCoverCard(7.dp, 3.dp), miniature = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(book.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = if (wide) 2 else 3, overflow = TextOverflow.Ellipsis)
                Text(source, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                Text(work.summary, style = MaterialTheme.typography.labelMedium,
                    color = if (work.failures > 0) colors.error else colors.primary)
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
    job: NovelDownloadJob, compact: Boolean, highlight: String, onBook: () -> Unit, resume: () -> Unit,
    pause: () -> Unit, remove: () -> Unit, cancel: () -> Unit,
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
    val operate = if (job.isActive) pause else resume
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
        if (failed) OfflineAction(Icons.Outlined.DeleteOutline, "移除失败记录", remove)
        else OfflineAction(Icons.Outlined.Close, "取消下载", cancel)
    }
}

@Composable
private fun OfflineAction(icon: ImageVector, label: String, action: () -> Unit) {
    MotionIconButton(onClick = action, modifier = Modifier.size(44.dp), tooltip = label) {
        Icon(icon, label, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
