package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import dev.mangaflow.enhancement.VideoEnhancementVersion
import dev.mangaflow.enhancement.EnhancementTaskPhase
import dev.mangaflow.enhancement.FrameMode
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.*
import dev.mangaflow.anime.downloads.*
import dev.mangaflow.anime.sources.isRetiredAnimeSource
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.*
import dev.mangaflow.ui.motion.*

internal data class AnimeDownloadSelection(
    val downloadId: String,
    val versionId: String? = null,
    val originalOnly: Boolean = false,
)

private data class AnimeDownloadListItem(val id: String, val subjectId: String, val status: AnimeDownloadStatus,
    val createdAt: Long)

private data class AnimeSavedEnhancementTarget(val id: String, val generation: String)

@Composable
internal fun AnimeDownloadsPanel(visible: Boolean, controller: AnimeController, state: AnimeScreenState,
    backdrop: HazeState, onDismiss: () -> Unit, onPlay: (AnimeDownloadSelection) -> Unit) {
    var pendingPlayback by remember { mutableStateOf<AnimeDownloadSelection?>(null) }
    LaunchedEffect(visible) { if (visible) pendingPlayback = null }
    MotionDialog(visible, onDismissRequest = onDismiss, maximumWidth = animePanelWidth(940.dp, 640.dp), properties = animePanelDialogProperties, onClosed = {
        val request = pendingPlayback
        pendingPlayback = null
        if (request != null) onPlay(request)
    }) {
        AnimePanelSurface(backdrop) {
            Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("离线下载", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    MotionIconButton(onClick = onDismiss, modifier = Modifier.size(44.dp), tooltip = "关闭离线下载") {
                        Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                    }
                }
                AnimeDownloadsContent(controller, state, backdrop,
                    onPlay = { pendingPlayback = it; onDismiss() }, modifier = Modifier.weight(1f, fill = false))
            }
        }
    }
}

/** Shared by library and player settings, keeping actions in the panel that owns the task. */
@Composable
internal fun AnimeDownloadsContent(controller: AnimeController, screen: AnimeScreenState, backdrop: HazeState,
    onPlay: (AnimeDownloadSelection) -> Unit, modifier: Modifier = Modifier,
    initialSavedDownload: AnimeDownloadEnqueueResult.AlreadySaved? = null) {
    val downloads by controller.downloads.state.collectAsStateWithLifecycle()
    val enhancement by controller.enhancements.state.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var selectedSubjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var collapsedSubjects by rememberSaveable { mutableStateOf(listOf<String>()) }
    var removing by remember { mutableStateOf<String?>(null) }
    var enhancementTarget by remember { mutableStateOf<AnimeSavedEnhancementTarget?>(null) }
    var actionsOpen by remember { mutableStateOf(false) }
    var actionsPresent by remember { mutableStateOf(false) }
    val positions = rememberSaveableStateHolder()
    val entriesById = remember(downloads.entries) { downloads.entries.associateBy(AnimeDownloadEntry::id) }
    var exactSavedReceipt by remember(initialSavedDownload) { mutableStateOf(initialSavedDownload) }
    val exactSaved = exactSavedReceipt?.let { receipt ->
        entriesById[receipt.id]?.takeIf { it.status == AnimeDownloadStatus.COMPLETED &&
            it.completedGeneration == receipt.completedGeneration }
    }
    // If this original was replaced or removed before the result opened, use the ordinary list.
    val savedViewKey = exactSaved?.let { "saved:${it.id}:${it.completedGeneration}" }
    val removal = removing?.let(entriesById::get)
    // Byte updates change the visible task, not its position in the directory.
    val directory = remember(downloads.entries) {
        downloads.entries.map { AnimeDownloadListItem(it.id, it.subject.id, it.status, it.createdAt) }
    }
    val counts = remember(directory) {
        val saved = directory.count { it.status == AnimeDownloadStatus.COMPLETED }
        val failed = directory.count { it.status == AnimeDownloadStatus.FAILED }
        listOf(directory.size, directory.size - saved, saved, failed)
    }
    val rows = remember(directory, filter) {
        directory.filter { entry ->
            when (filter) {
                1 -> entry.status != AnimeDownloadStatus.COMPLETED
                2 -> entry.status == AnimeDownloadStatus.COMPLETED
                3 -> entry.status == AnimeDownloadStatus.FAILED
                else -> true
            }
        }.sortedByDescending { it.createdAt }
    }
    val downloadGroups = remember(rows) { rows.groupBy(AnimeDownloadListItem::subjectId) }
    val selectedWork = selectedSubjectId?.takeIf(downloadGroups::containsKey)
    val versionsByDownload = remember(enhancement.entries) { enhancement.entries.groupBy { it.downloadId } }
    val readyRows = remember(rows) { rows.filter { it.status == AnimeDownloadStatus.COMPLETED } }
    Column(modifier.fillMaxWidth()) {
        val target = enhancementTarget
        if (target != null) {
            val saved = entriesById[target.id]?.takeIf { it.status == AnimeDownloadStatus.COMPLETED &&
                it.completedGeneration == target.generation }
            AnimeSavedEnhancementPane(target, saved, controller, onBack = {
                if (enhancementTarget == target) enhancementTarget = null
            }, onSubmit = { choice ->
                if (enhancementTarget != target) "原下载已变化，请重新选择增强"
                else controller.enhanceDownloadWithChoice(target.id, target.generation, choice).also {
                    if (it == null) enhancementTarget = null
                }
            }, modifier = Modifier.weight(1f, fill = false))
        } else if (removal != null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AnimePoster(removal.subject, Modifier.width(40.dp).height(58.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(removal.subject.title, style = MaterialTheme.typography.titleSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        AnimeQuietLabel(listOfNotNull(animeEpisodeLabel(removal.episode),
                            animeEpisodeSubtitle(removal.episode)).joinToString(" · "))
                    }
                }
                Text("移除这集的下载任务与本地视频。", style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MotionTextButton(onClick = { removing = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
                    MotionButton(onClick = { controller.removeDownload(removal.id); removing = null },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError)) { Text("移除下载") }
                }
            }
        } else {
            if (exactSaved != null) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("已下载原片", style = MaterialTheme.typography.titleSmall)
                    AnimeQuietLabel("没有重复创建下载。可在本集菜单中手动增强。")
                }
                MotionTextButton(onClick = { exactSavedReceipt = null }, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("查看全部")
                }
            } else Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BoxWithConstraints(Modifier.weight(1f)) {
                    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val compact = maxWidth < 292.dp * scale
                    val labels = if (compact) listOf("全部", "未完", "离线", "失败")
                        else listOf("全部", "待完成", "可离线", "失败")
                    val summaries = remember(counts) {
                        listOf("全部下载", "待完成", "可离线", "下载失败").mapIndexed { index, name ->
                            "$name · ${counts[index]} 集"
                        }
                    }
                    MotionTabs(filter, if (maxWidth >= 524.dp * scale) summaries else labels,
                        onSelect = { filter = it; selectedSubjectId = null },
                        modifier = Modifier.fillMaxWidth().motionInputGate(!actionsPresent), controlHeight = 44.dp,
                        treatment = MotionTabTreatment.Soft, fullWidthIndicator = true, hoverLens = true,
                        tooltips = summaries, enabled = !actionsPresent)
                }
                Box {
                    MotionIconButton(onClick = { actionsOpen = true }, enabled = !actionsPresent,
                        modifier = Modifier.size(44.dp), tooltip = "下载选项") {
                        Icon(Icons.Outlined.MoreHoriz, "下载选项", Modifier.size(20.dp))
                    }
                    CompactGlassPopover(actionsOpen, backdrop, onDismiss = { actionsOpen = false },
                        actionNavigation = true, onPresenceChange = { actionsPresent = it }) {
                        AnimeQuietLabel(when {
                            controller.downloads.capabilities.systemBackgroundExecution -> "Android 可在后台继续下载。"
                            controller.downloads.capabilities.processBackgroundExecution -> "窗口在后台可继续下载，退出后可手动续传。"
                            else -> "返回应用后可以继续下载。"
                        }, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        val running = downloads.entries.count { it.status == AnimeDownloadStatus.DOWNLOADING }
                        val waiting = downloads.entries.count {
                            it.status == AnimeDownloadStatus.QUEUED || it.status == AnimeDownloadStatus.WAITING
                        }
                        Text("同时下载剧集", Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.titleSmall)
                        AnimeQuietLabel("执行中 $running 集 · 排队 $waiting 集",
                            Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                        for (limit in animeDownloadParallelismChoices) {
                            ActionMenuRow(ActionMenuEntry(
                                if (limit == DEFAULT_ANIME_DOWNLOAD_PARALLELISM) "1 集（默认）" else "$limit 集",
                                enabled = !downloads.loading, selected = downloads.concurrentEpisodes == limit,
                                onClick = {
                                    controller.downloads.setConcurrentEpisodes(limit)
                                    actionsOpen = false
                                }))
                        }
                        AnimeQuietLabel(if (downloads.occupiedSlots > downloads.concurrentEpisodes)
                            "现有任务结束后按新集数上限启动；不会中断下载。"
                        else "只控制同时下载的集数；优先保障当前播放。",
                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        Text("单集 HLS 分段并行", Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.titleSmall)
                        for (limit in animeHlsSegmentParallelismChoices) {
                            ActionMenuRow(ActionMenuEntry(
                                if (limit == DEFAULT_HLS_SEGMENTS_PER_EPISODE) "1 段（默认）" else "$limit 段",
                                enabled = !downloads.loading, selected = downloads.hlsSegmentsPerEpisode == limit,
                                onClick = {
                                    controller.downloads.setHlsSegmentsPerEpisode(limit)
                                    actionsOpen = false
                                }))
                        }
                        AnimeQuietLabel("离线媒体传输任务总上限 $ANIME_MEDIA_TRANSFER_LIMIT；下次 HLS 下载或继续时生效。普通视频文件仍不分段。",
                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        if (readyRows.isNotEmpty()) {
                            CompactMenuAction(Icons.Outlined.AutoAwesome, "增强此分类全部作品的已下载剧集（${readyRows.size}）", onClick = {
                                actionsOpen = false
                                readyRows.forEach { controller.enhanceDownload(it.id) }
                            })
                        }
                    }
                }
            }
            AnimePaneLayout(modifier = Modifier.weight(1f, fill = false), railWidth = 208.dp,
                selectionKey = savedViewKey ?: (filter to selectedWork),
                minimumWidth = 716.dp, showSidebar = exactSaved == null && downloadGroups.size > 1, sidebar = {
                    AnimeScrollableList(Modifier.fillMaxSize(), userScrollEnabled = !actionsPresent,
                        contentPadding = PaddingValues(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        item(key = "all") {
                            AnimePaneChoice("全部番剧", selectedWork == null, { selectedSubjectId = null },
                                count = downloadGroups.size.toString(), enabled = !actionsPresent)
                        }
                        downloadGroups.forEach { (subjectId, episodes) ->
                            item(key = "work:$subjectId") {
                                AnimePaneChoice(entriesById.getValue(episodes.first().id).subject.title, selectedWork == subjectId,
                                    { selectedSubjectId = subjectId }, detail = "${episodes.size} 集", enabled = !actionsPresent)
                            }
                        }
                    }
                }) { wide ->
                val groupId = selectedWork.takeIf { wide && exactSaved == null }
                val shownGroups = if (exactSaved != null) mapOf(exactSaved.subject.id to directory.filter { it.id == exactSaved.id })
                    else if (groupId == null) downloadGroups else downloadGroups.filterKeys { it == groupId }
                val positionKey = savedViewKey ?: if (groupId == null) filter else "$filter:$groupId"
                positions.SaveableStateProvider(positionKey) {
                    val scroll = rememberLazyListState()
                    AnimeScrollableList(Modifier.fillMaxWidth().motionInputGate(!actionsPresent), state = scroll,
                        userScrollEnabled = !actionsPresent, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        downloads.readIssue?.let { issue ->
                            item(key = "download-read-issue") {
                                when (issue) {
                                    is AnimeDownloadReadIssue.Unavailable -> AnimeDiscoveryInlineStatus(
                                        "无法读取已有离线记录", showIssue = true,
                                        detail = issue.detail + "\n现有列表可能不完整。")
                                    AnimeDownloadReadIssue.Partial -> AnimeDiscoveryInlineStatus(
                                        if (rows.isEmpty()) "无法确认此分类是否为空" else "部分下载记录暂不可读",
                                        showIssue = true, detail = "未能读取的记录暂不显示，原有离线文件未因读取失败而删除。")
                                }
                            }
                        }
                        downloads.notice?.let { notice ->
                            item(key = "download-notice") { AnimeDiscoveryInlineStatus(notice) }
                        }
                        enhancement.notice?.let { notice ->
                            item(key = "enhancement-notice") { AnimeDiscoveryInlineStatus(notice) }
                        }
                        when {
                            exactSaved == null && downloads.loading && rows.isEmpty() -> item(key = "loading") {
                                AnimeMessage("正在读取下载任务", icon = Icons.Outlined.Download)
                            }
                            exactSaved == null && rows.isEmpty() && downloads.readIssue == null -> item(key = "empty") {
                                val (title, detail) = when (filter) {
                                    1 -> "没有待完成的下载" to null
                                    2 -> "还没有可离线观看的剧集" to "下载完成的剧集会出现在这里。"
                                    3 -> "没有失败的下载" to "重试后的任务可以在待完成中查看。"
                                    else -> "还没有离线下载" to "在播放器设置中选择下载当前集。"
                                }
                                AnimeMessage(title, detail, icon = Icons.Outlined.Download)
                            }
                        }
                        shownGroups.forEach { (subjectId, episodes) ->
                            val canCollapse = filter != 3 && groupId == null && episodes.size > 1
                            val expanded = !canCollapse || subjectId !in collapsedSubjects
                            item(key = "work:$subjectId") {
                                val subject = entriesById.getValue(episodes.first().id).subject
                                val disclosure = if (!canCollapse) Modifier else Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                                    .clickable(enabled = !actionsPresent, role = Role.Button,
                                        onClickLabel = if (expanded) "收起${subject.title}的剧集" else "展开${subject.title}的剧集") {
                                        collapsedSubjects = if (expanded) collapsedSubjects + subjectId else collapsedSubjects - subjectId
                                    }
                                Row(Modifier.fillMaxWidth().padding(top = 8.dp).then(disclosure).padding(vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    AnimePoster(subject, Modifier.size(if (wide) 55.dp else 48.dp, if (wide) 80.dp else 72.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text(subject.title, Modifier.semantics { heading() },
                                            style = animeWorkTitleStyle(),
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        val saved = episodes.count { it.status == AnimeDownloadStatus.COMPLETED }
                                        val running = episodes.count { it.status == AnimeDownloadStatus.DOWNLOADING }
                                        val failed = episodes.count { it.status == AnimeDownloadStatus.FAILED }
                                        AnimeQuietLabel(listOfNotNull(when (filter) {
                                            1 -> "${episodes.size} 集待完成"
                                            2 -> "$saved 集可离线"
                                            3 -> "$failed 集下载失败"
                                            else -> "$saved / ${episodes.size} 集可离线"
                                        }, running.takeIf { it > 0 }?.let { "$it 集下载中" },
                                            failed.takeIf { filter != 3 && it > 0 }?.let { "$it 集失败" }).joinToString(" · "))
                                    }
                                    if (canCollapse) Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        null, Modifier.padding(end = 10.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (expanded) items(episodes, key = { "download:${it.id}" }, contentType = { "episode" }) { item ->
                                val entry = entriesById.getValue(item.id)
                                AnimeDownloadRow(entry, screen, backdrop, onPlay = { onPlay(AnimeDownloadSelection(entry.id)) },
                                    onPause = { controller.pauseDownload(entry.id) }, onResume = { controller.resumeDownload(entry.id) },
                                    onRemove = { removing = entry.id }, versions = versionsByDownload[entry.id].orEmpty()
                                        .filter { it.belongsToOriginal(entry) },
                                    onEnhance = { controller.enhanceDownload(entry.id) },
                                    onChooseEnhancement = { generation ->
                                        enhancementTarget = AnimeSavedEnhancementTarget(entry.id, generation)
                                    },
                                    onOriginal = { onPlay(AnimeDownloadSelection(entry.id, originalOnly = true)) },
                                    onPlayVersion = { onPlay(AnimeDownloadSelection(entry.id, versionId = it)) },
                                    onPauseVersion = controller.enhancements::pause, onResumeVersion = controller.enhancements::resume,
                                    onCancelVersion = controller.enhancements::cancelVersion,
                                    onRemoveVersion = { controller.enhancements.removeVersion(it) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** An inline one-shot editor keeps both library and playback download panels in the same scope. */
@Composable
private fun AnimeSavedEnhancementPane(target: AnimeSavedEnhancementTarget, saved: AnimeDownloadEntry?,
    controller: AnimeController, onBack: () -> Unit,
    onSubmit: (AnimeEpisodeDownloadChoice.Enhance) -> String?, modifier: Modifier = Modifier) {
    val inventory by controller.offlineDownloadInventory.collectAsStateWithLifecycle()
    val options = remember(inventory) { inventory.animeOfflineDownloadChoices(true, true) }
    var draft by remember(target) { mutableStateOf(AnimeEpisodeDownloadChoice.Enhance(null, FrameMode.ORIGINAL, null)) }
    var failure by remember(target) { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MotionIconButton(onClick = onBack, modifier = Modifier.size(44.dp), tooltip = "返回下载") {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回下载")
            }
            Text("离线增强", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        AnimeScrollableList(Modifier.fillMaxWidth().weight(1f, fill = false),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (saved == null) {
                item { AnimeDiscoveryInlineStatus("原下载已变化，请返回下载列表重新选择", showIssue = true) }
            } else {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(saved.subject.title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        AnimeQuietLabel(listOfNotNull(animeEpisodeLabel(saved.episode), animeEpisodeSubtitle(saved.episode),
                            saved.sourceName.takeIf(String::isNotBlank)).distinct().joinToString(" · "))
                        AnimeQuietLabel("仅处理已下载原片，另存增强版。不会更改当前播放或全局设置。")
                    }
                }
                if (options.isAvailable) item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AnimeOfflineEnhancementFields(options, draft, enabled = true, canTryOfflineFrames = true) {
                            draft = it(draft); failure = null
                        }
                    }
                } else item { AnimeQuietLabel("尚未确认有可用的离线增强组件或模型；原片仍可播放。") }
                failure?.let { message -> item { AnimeDiscoveryInlineStatus(message, showIssue = true) } }
                item {
                    MotionButton(onClick = { failure = onSubmit(draft) },
                        enabled = options.policy(draft) != null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("创建离线增强版")
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimeDownloadRow(entry: AnimeDownloadEntry, screen: AnimeScreenState, backdrop: HazeState,
    onPlay: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onRemove: () -> Unit,
    versions: List<VideoEnhancementVersion>, onEnhance: () -> Unit, onChooseEnhancement: (String) -> Unit, onOriginal: () -> Unit,
    onPlayVersion: (String) -> Unit, onPauseVersion: (String) -> Unit, onResumeVersion: (String) -> Unit,
    onCancelVersion: (VideoEnhancementVersion) -> Unit, onRemoveVersion: (VideoEnhancementVersion) -> Unit) {
    val completed = entry.status == AnimeDownloadStatus.COMPLETED
    var menu by remember(entry.id, completed) { mutableStateOf(false) }
    var menuPresent by remember(entry.id) { mutableStateOf(false) }
    var removeRequested by remember(entry.id) { mutableStateOf(false) }
    var originalRequested by remember(entry.id) { mutableStateOf(false) }
    var requestedEnhancementGeneration by remember(entry.id) { mutableStateOf<String?>(null) }
    var versionsExpanded by rememberSaveable(entry.id) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val retired = isRetiredAnimeSource(entry.sourceId)
    val active = entry.status == AnimeDownloadStatus.DOWNLOADING ||
        entry.status == AnimeDownloadStatus.QUEUED || entry.status == AnimeDownloadStatus.WAITING
    val action = when {
        completed -> onPlay
        active -> onPause
        else -> onResume
    }
    val actionLabel = when {
        completed -> "播放离线视频"
        active -> "暂停下载"
        entry.status == AnimeDownloadStatus.FAILED -> "重试下载"
        else -> "继续下载"
    }
    val episodeLabel = animeEpisodeLabel(entry.episode)
    val interaction = remember(entry.id) { MutableInteractionSource() }
    val shape = RoundedCornerShape(14.dp)
    val titleAction = if (completed) Modifier.motionPress(interaction, !menuPresent)
        .clickable(enabled = !menuPresent, interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = actionLabel, onClick = action) else Modifier
    Column(Modifier.fillMaxWidth().clip(shape)
        .background(if (entry.status == AnimeDownloadStatus.FAILED) colors.errorContainer.copy(alpha = .32f)
            else colors.surfaceContainerLow)
        .padding(start = 14.dp, end = 3.dp)
        .padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.weight(1f).heightIn(min = 44.dp).then(titleAction),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(listOfNotNull(episodeLabel, animeEpisodeSubtitle(entry.episode)).joinToString(" · "),
                        style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val source = entry.sourceName.ifBlank { animeSourceName(entry.sourceId, screen) }
                    val status = if (!completed && retired) "原来源已下架" else animeDownloadStatus(entry.status)
                    val palette = mangaStatusColors()
                    val indicator = when (entry.status) {
                        AnimeDownloadStatus.COMPLETED -> palette.success
                        AnimeDownloadStatus.DOWNLOADING -> palette.activity
                        AnimeDownloadStatus.FAILED -> palette.error
                        AnimeDownloadStatus.QUEUED, AnimeDownloadStatus.WAITING -> palette.waiting
                        AnimeDownloadStatus.PAUSED -> palette.neutral
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Spacer(Modifier.size(5.dp).background(indicator, CircleShape))
                        Text(listOf(status, source, entry.edition).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    val preparation = entry.postAction as? AnimeDownloadPostAction.Enhance
                    if (preparation != null) when (val outcome = preparation.outcome) {
                        is AnimeDownloadEnhancementOutcome.Rejected -> AnimeQuietLabel("增强未开始：${outcome.reason}")
                        is AnimeDownloadEnhancementOutcome.Accepted -> if (versions.none { it.id == outcome.versionId })
                            AnimeQuietLabel("此下载曾登记增强；未找到可展示的增强版本。") else Unit
                        null -> AnimeQuietLabel(if (completed) "原片已下载，等待登记离线增强" else "原片完成后再尝试离线增强")
                    }
                }
                if (completed) Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(32.dp).background(colors.primaryContainer, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp), tint = colors.onPrimaryContainer)
                    }
                }
            }
            if (!completed && !retired) MotionTextButton(onClick = action, enabled = !menuPresent,
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$actionLabel · $episodeLabel" },
                contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(when {
                    active -> Icons.Outlined.Pause
                    entry.status == AnimeDownloadStatus.FAILED -> Icons.Outlined.Refresh
                    else -> Icons.Outlined.PlayArrow
                }, null, Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (active) "暂停" else if (entry.status == AnimeDownloadStatus.FAILED) "重试" else "继续",
                    maxLines = 1)
            }
            Box {
                MotionIconButton(onClick = { menu = true }, enabled = !menu && !menuPresent,
                    modifier = Modifier.size(if (desktop) 36.dp else 44.dp), tooltip = "管理下载") {
                    Icon(Icons.Outlined.MoreHoriz, "管理下载", Modifier.size(19.dp))
                }
                AnchoredActionMenu(menu, if (!menu) emptyList() else buildList {
                    if (completed) {
                        add(ActionMenuEntry("按全局设置增强此集", icon = Icons.Outlined.AutoAwesome, onClick = onEnhance))
                        entry.completedGeneration?.let { generation ->
                            add(ActionMenuEntry("选择画质与补帧", icon = Icons.Outlined.Tune) {
                                requestedEnhancementGeneration = generation
                            })
                        }
                        add(ActionMenuEntry("播放原始版", icon = Icons.Outlined.PlayArrow) { originalRequested = true })
                    }
                    add(ActionMenuEntry("移除下载", icon = Icons.Outlined.DeleteOutline, destructive = true) {
                        removeRequested = true
                    })
                }, onDismiss = { menu = false }, backdrop = backdrop, onPresenceChange = { present ->
                    menuPresent = present
                    if (!present) {
                        if (removeRequested) { removeRequested = false; onRemove() }
                        else if (originalRequested) { originalRequested = false; onOriginal() }
                        else requestedEnhancementGeneration?.let { generation ->
                            requestedEnhancementGeneration = null; onChooseEnhancement(generation)
                        }
                    }
                })
            }
        }
        val total = entry.totalBytes?.takeIf { it > 0L }
        val files = entry.totalFiles?.takeIf { it > 1 && !completed }
        val byteFraction = total?.let { (entry.downloadedBytes.toDouble() / it).toFloat().coerceIn(0f, 1f) }
        val fraction = byteFraction ?: files?.let { (entry.completedFiles.toFloat() / it).coerceIn(0f, 1f) }
        val sizeLabel = if (total != null && !completed) {
            animeDownloadBytes(entry.downloadedBytes) + " / " + animeDownloadBytes(total)
        } else entry.downloadedBytes.takeIf { it > 0L }?.let(::animeDownloadBytes)
        val progressLabel = listOfNotNull(
        total?.takeIf { !completed }?.let { "${dev.mangaflow.ui.measuredTransferPercent(entry.downloadedBytes, it)}%" },
            sizeLabel,
            files?.let { "${entry.completedFiles} / $it 个文件" },
        ).joinToString(" · ")
        if (progressLabel.isNotBlank()) AnimeQuietLabel(progressLabel, Modifier.padding(end = 8.dp))
        if (fraction != null && !completed) key(entry.id, byteFraction != null, total, files) {
            AnimeDownloadProgress(fraction, if (byteFraction != null) "已接收字节" else "已保存文件",
                Modifier.padding(end = 7.dp))
        }
        entry.error?.takeIf { it.isNotBlank() }?.let {
            AnimeDiscoveryInlineStatus(it, showIssue = entry.status == AnimeDownloadStatus.FAILED)
        }
        if (versions.isNotEmpty()) {
            val preparing = versions.count { version ->
                version.phase == EnhancementTaskPhase.QUEUED || version.phase == EnhancementTaskPhase.WAITING ||
                    version.phase == EnhancementTaskPhase.RUNNING
            }
            val versionLabel = when {
                versionsExpanded -> "收起增强版本"
                preparing > 0 -> "增强版本 · $preparing 个处理中"
                else -> "增强版本 · ${versions.size}"
            }
            MotionTextButton(onClick = { versionsExpanded = !versionsExpanded }, enabled = !menuPresent,
                modifier = Modifier.heightIn(min = 48.dp).semantics {
                    stateDescription = if (versionsExpanded) "已展开" else "已收起"
                }) {
                Icon(if (versionsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null,
                    Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(versionLabel)
            }
        }
        if (versionsExpanded) for (version in versions) key(version.id) {
            var versionMenuPresent by remember(version.id) { mutableStateOf(false) }
            var removeVersionRequested by remember(version.id) { mutableStateOf<VideoEnhancementVersion?>(null) }
            var cancelVersionRequested by remember(version.id) { mutableStateOf<VideoEnhancementVersion?>(null) }
            val working = version.phase in setOf(EnhancementTaskPhase.QUEUED, EnhancementTaskPhase.WAITING, EnhancementTaskPhase.RUNNING)
            val canCancel = version.canCancel
            val canClear = version.phase == EnhancementTaskPhase.COMPLETED
            // A finished task cannot turn a pressed “cancel” command into “delete”.
            var versionMenu by remember(version.id, canCancel, canClear) { mutableStateOf(false) }
            val versionAction = when {
                version.phase == EnhancementTaskPhase.COMPLETED -> "播放增强版"
                working -> "暂停增强"
                version.phase == EnhancementTaskPhase.FAILED -> "重试增强"
                else -> "继续增强"
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text("增强 · ${version.label}", style = MaterialTheme.typography.labelMedium)
                    val phaseLabel = if (version.registeringHandoff) "正在登记增强" else version.phase.label
                    AnimeQuietLabel(phaseLabel + (version.progress?.processingFps?.let {
                        " · 处理 ${(it * 10).toInt() / 10.0} 帧/秒" } ?: ""))
                }
                if (!version.registeringHandoff && version.phase != EnhancementTaskPhase.CANCELLED) MotionIconButton(onClick = {
                    when { version.phase == EnhancementTaskPhase.COMPLETED -> onPlayVersion(version.id)
                        working -> onPauseVersion(version.id); else -> onResumeVersion(version.id) }
                }, enabled = !menuPresent && !versionMenuPresent,
                    tooltip = versionAction, modifier = Modifier.size(48.dp)) {
                    Icon(when { version.phase == EnhancementTaskPhase.COMPLETED -> Icons.Outlined.PlayArrow
                        working -> Icons.Outlined.Pause; else -> Icons.Outlined.Refresh },
                        "$versionAction · ${version.label}", Modifier.size(19.dp))
                }
                if (canCancel || canClear || versionMenuPresent) Box {
                    MotionIconButton(onClick = { versionMenu = true }, enabled = !menuPresent && !versionMenuPresent,
                        tooltip = "管理增强版本", modifier = Modifier.size(if (desktop) 36.dp else 48.dp)) {
                        Icon(Icons.Outlined.MoreHoriz, "管理增强版本 · ${version.label}", Modifier.size(18.dp))
                    }
                    AnchoredActionMenu(versionMenu, when {
                        !versionMenu -> emptyList()
                        canCancel -> listOf(ActionMenuEntry("取消增强", icon = Icons.Outlined.Close) {
                            cancelVersionRequested = version
                        })
                        canClear -> listOf(ActionMenuEntry("清理增强版", icon = Icons.Outlined.DeleteOutline,
                            destructive = true) { removeVersionRequested = version })
                        else -> emptyList()
                    }, onDismiss = { versionMenu = false }, backdrop = backdrop, onPresenceChange = { present ->
                        versionMenuPresent = present
                        if (!present) {
                            versionMenu = false
                            removeVersionRequested?.let { request ->
                                removeVersionRequested = null
                                onRemoveVersion(request)
                            } ?: cancelVersionRequested?.let { request ->
                                cancelVersionRequested = null
                                onCancelVersion(request)
                            }
                        }
                    })
                }
            }
            val completed = version.progress?.completed
            val enhancedTotal = version.progress?.total?.takeIf { it > 0 }
            if (working && completed != null && enhancedTotal != null) AnimeDownloadProgress(
                (completed.toDouble() / enhancedTotal).toFloat().coerceIn(0f, 1f), "增强进度")
            version.reason?.let { AnimeQuietLabel(it) }
        }
    }
}

@Composable
private fun AnimeDownloadProgress(fraction: Float, label: String, modifier: Modifier = Modifier) {
    AnimeProgressTrack(fraction, modifier.semantics {
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
    })
}

private fun animeDownloadStatus(status: AnimeDownloadStatus): String = when (status) {
    AnimeDownloadStatus.QUEUED -> "排队中"
    AnimeDownloadStatus.DOWNLOADING -> "下载中"
    AnimeDownloadStatus.WAITING -> "等待继续"
    AnimeDownloadStatus.PAUSED -> "已暂停"
    AnimeDownloadStatus.COMPLETED -> "可离线"
    AnimeDownloadStatus.FAILED -> "下载失败"
}

private fun animeDownloadBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0L)
    val (unit, divisor) = when {
        value >= 1_073_741_824L -> "GB" to 1_073_741_824L
        value >= 1_048_576L -> "MB" to 1_048_576L
        value >= 1_024L -> "KB" to 1_024L
        else -> "B" to 1L
    }
    val tenths = if (divisor == 1L) value else (value.toDouble() / divisor * 10).toLong()
    return (if (divisor == 1L) tenths.toString() else (tenths / 10).toString() + "." + tenths % 10) + " " + unit
}
