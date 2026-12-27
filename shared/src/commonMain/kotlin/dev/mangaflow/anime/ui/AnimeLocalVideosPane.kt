package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.*
import dev.mangaflow.storage.compareByNatural
import dev.mangaflow.ui.dismissSearchKeyboardOnScroll
import dev.mangaflow.ui.requestSearchFocus
import dev.mangaflow.ui.CompactGlassPopover
import dev.mangaflow.ui.CompactMenuAction
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.rememberFolderPicker
import dev.mangaflow.ui.platform.rememberMultipleDocumentPicker
import dev.mangaflow.ui.platform.rememberOpenDocumentPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private class VideoPick(val queue: LocalAnimeQueue?, val replacing: LocalAnimeFile? = null)
private class VideoUndo(val previous: LocalAnimeQueue, val next: LocalAnimeQueue?)

/** Pickers own no durable grants. A stale callback cannot replace a later list or initiate playback. */
@Composable
internal fun AnimeLocalVideosPane(controller: AnimeController, screen: AnimeScreenState, backdrop: HazeState,
    onPlay: (AnimeDownloadSelection) -> Unit, modifier: Modifier = Modifier) {
    val store = controller.localVideos
    val queue by store.queue.collectAsStateWithLifecycle()
    val positions by store.positions.collectAsStateWithLifecycle()
    val saveIssue by store.saveIssue.collectAsStateWithLifecycle()
    val scanScope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    var picker by remember { mutableStateOf<VideoPick?>(null) }
    var scan by remember { mutableStateOf<Job?>(null) }
    val scanProgress = remember { MutableStateFlow<Pair<Int, Int>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<VideoUndo?>(null) }
    var cleared by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var query by remember { mutableStateOf("") }
    val current = queue
    val files = current?.files.orEmpty()
    val selected = controller.playingLocalQueue?.file(screen.selectedEpisodeId)?.key
    val input = remember(current) { AnimeSearchInput(query) }
    val filtering = files.size >= 10 || query.isNotEmpty()
    val visit = controller.relatedSourceVisit
    val actions = picker == null && scan == null
    fun apply(next: LocalAnimeQueue?, feedback: String) {
        if (!store.replace(current, next)) {
            message = "列表已更新，请重新选择。"
            return
        }
        undo = current?.let { VideoUndo(it, next) }
        cleared = null
        message = feedback
        query = ""
    }
    fun read(uris: List<String>, folder: Boolean) {
        val expected = picker ?: return
        picker = null
        if (expected.queue !== store.queue.value || expected.queue !== current || uris.isEmpty() || scan != null) return
        message = null
        undo = null
        cleared = null
        scanProgress.value = null
        scan = scanScope.launch {
            try {
                val selection = store.scan(uris, folder) { done, total -> scanProgress.value = done to total }
                store.initialize()
                if (current !== store.queue.value) return@launch
                val replacement = expected.replacing
                val skipped = if (selection.skipped == 0) "" else " · 跳过 ${selection.skipped} 个无效或重复文件"
                if (replacement != null) {
                    val fresh = selection.queue.files.singleOrNull()
                    if (fresh == null || fresh.key != replacement.key || current == null ||
                        current.files.none { it === replacement }) {
                        message = "文件或版本不一致，原进度已保留。可选择「添加文件」单独播放。"
                        return@launch
                    }
                    val next = LocalAnimeQueue(current.files.map { if (it === replacement) fresh else it })
                    if (store.replace(current, next)) message = "已重新连接原文件，播放位置已保留。"
                } else {
                    val merged = if (folder || current == null) selection.queue else {
                        val combined = (current.files + selection.queue.files).associateBy { it.key }.values
                        if (combined.size > LOCAL_VIDEO_LIMIT) {
                            message = "列表最多容纳 $LOCAL_VIDEO_LIMIT 个视频，请先移除部分条目。"
                            return@launch
                        }
                        LocalAnimeQueue(combined.sortedWith(compareByNatural(LocalAnimeFile::label)))
                    }
                    apply(merged, "已整理 ${merged.files.size} 个视频$skipped")
                    list.requestScrollToItem(0)
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                message = "未能读取视频。请检查文件格式和授权，或分批选择，每次最多 $LOCAL_VIDEO_LIMIT 个。"
            } finally {
                scan = null
            }
        }
    }
    val multiple = rememberMultipleDocumentPicker { read(it, false) }
    val folder = rememberFolderPicker { read(listOfNotNull(it), true) }
    val replacement = rememberOpenDocumentPicker { read(listOfNotNull(it), false) }
    fun choose(replacing: LocalAnimeFile? = null, directory: Boolean = false) {
        if (picker != null || scan != null || current !== store.queue.value) return
        picker = VideoPick(current, replacing)
        try {
            when {
                directory -> folder.launch(null)
                replacing != null -> replacement.launch(arrayOf("video/*"))
                else -> multiple.launch(arrayOf("video/*"))
            }
        } catch (_: Exception) {
            picker = null
            message = "无法打开系统文件选择器，请稍后重试。"
        }
    }

    fun play(index: Int, fromStart: Boolean = false) {
        if (current == null || current !== store.queue.value || picker != null || scan != null ||
            controller.relatedSourceVisit != visit || controller.state.value.resolving) return
        val episode = current.detail.episodes.getOrNull(index) ?: return
        onPlay(AnimeDownloadSelection.Local(current, episode, controller.localVideoVisit, fromStart))
    }
    val indices = remember(files, query) {
        val term = query.trim()
        files.indices.filter { i -> term.isEmpty() || files[i].label.contains(term, ignoreCase = true) ||
            (i + 1).toString() == term }
    }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (scan != null) {
                val checked by scanProgress.collectAsStateWithLifecycle()
                val count = checked
                if (count == null) MotionBusyIndicator(Modifier.size(17.dp), strokeWidth = 1.5.dp)
                else MotionBusyIndicator({ count.first.toFloat() / count.second }, Modifier.size(17.dp), strokeWidth = 1.5.dp)
                Text(count?.let { "核对视频 · ${it.first} / ${it.second}" } ?: "正在读取本机视频",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                MotionTextButton({ scan?.cancel() }, Modifier.heightIn(min = 48.dp)) { Text("取消") }
            } else {
                MotionButton(onClick = { choose() }, enabled = actions, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Icon(Icons.Outlined.VideoLibrary, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (files.isEmpty()) "选择视频" else "添加文件", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                MotionTextButton({ choose(directory = true) }, Modifier.weight(1f).heightIn(min = 48.dp),
                    enabled = actions, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Icon(Icons.Outlined.FolderOpen, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (files.isEmpty()) "打开目录" else "换用目录", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (current != null) MotionIconButton(onClick = {
                    apply(null, "已清空本次列表，原文件和播放位置保留。")
                }, enabled = actions, modifier = Modifier.size(48.dp), tooltip = "清空播放列表，保留原文件") {
                    Icon(Icons.Outlined.PlaylistRemove, "清空播放列表，保留原文件", Modifier.size(20.dp))
                }
            }
        }
        val receipt = message
        if (receipt != null || saveIssue) {
            val change = undo
            val bookmark = cleared
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(receipt ?: "播放位置暂时仅在本次会话中可用。",
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    color = if (receipt == null) colors.error else colors.onSurfaceVariant)
                if (change != null && current === change.next) MotionTextButton({
                    if (store.replace(change.next, change.previous)) {
                        message = "已恢复原列表。"
                        query = ""
                    }
                    undo = null
                }, enabled = actions, modifier = Modifier.heightIn(min = 48.dp)) { Text("撤销") }
                else if (bookmark != null && bookmark.first !in positions) MotionTextButton({
                    val live = controller.state.value
                    if (current === store.queue.value && !live.resolving && bookmark.first !in store.positions.value &&
                        controller.playingLocalQueue?.file(live.selectedEpisodeId)?.key != bookmark.first) {
                        store.save(bookmark.first, bookmark.second)
                        message = "已恢复原进度。"
                    } else message = "播放位置已变化，保留最新进度。"
                    cleared = null
                }, enabled = actions, modifier = Modifier.heightIn(min = 48.dp)) { Text("撤销") }
                if (receipt != null) MotionIconButton({
                    message = null
                    undo = null
                    cleared = null
                }, Modifier.size(44.dp), tooltip = "关闭提示") {
                    Icon(Icons.Outlined.Close, "关闭提示", Modifier.size(17.dp))
                }
            }
        }
        AnimeScrollableList(Modifier.weight(1f, fill = false).fillMaxWidth()
            .dismissSearchKeyboardOnScroll(actions && filtering), state = list,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (current == null) item(key = "local-intro") {
                AnimeMessage("用本机视频开始播放",
                    "可多选视频，或按文件名自然顺序整理目录。直接读取 MP4、MKV、WebM 和 TS。列表仅本次会话可用，重新选择原文件可续播。",
                    icon = Icons.Outlined.VideoLibrary)
            }
            if (current != null) {
                item(key = "local-info") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("播放列表 · ${files.size} 个视频", Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleSmall)
                        AnimeQuietLabel("列表仅本次可用。按名称顺序排列，移除条目会保留原文件。")
                        if (controller.playingLocalQueue != null && controller.playingLocalQueue !== current)
                            AnimeQuietLabel("当前视频继续播放，选择视频后启用新列表。")
                    }
                }
                if (filtering) item(key = "local-find") {
                    AnimeSearchField(query, { query = it }, "按文件名或序号查找", enabled = actions,
                        showLabel = false, directory = true, emptyHint = "按文件名或序号查找", input = input,
                        revealResults = if (indices.isEmpty()) null else ({
                            scanScope.launch {
                                if (store.queue.value !== current) return@launch
                                list.scrollToItem(2)
                                input.results.requestSearchFocus { store.queue.value === current && actions }
                            }
                        }))
                }
                if (indices.isEmpty()) item(key = "local-empty") {
                    AnimeMessage("没有匹配的视频", action = "清除筛选", onAction = { query = "" })
                }
                itemsIndexed(indices, key = { _, index -> files[index].key }) { _, index ->
                    val file = files[index]
                    val position = positions[file.key]
                    var open by remember(current, file) { mutableStateOf(false) }
                    val playing = selected == file.key
                    val enabled = actions && !screen.resolving
                    Row(Modifier.fillMaxWidth().animeSearchResults(input, filtering && enabled) {
                        scanScope.launch {
                            if (store.queue.value !== current) return@launch
                            list.scrollToItem(1)
                            input.field.requestSearchFocus { store.queue.value === current && actions }
                        }
                    }, verticalAlignment = Alignment.CenterVertically) {
                        LocalVideoRow(file, index, position, playing, enabled, { play(index) }, Modifier.weight(1f))
                        Box {
                            MotionIconButton({ open = true }, enabled = enabled, modifier = Modifier.size(48.dp),
                                tooltip = "视频选项") {
                                Icon(Icons.Outlined.MoreHoriz, "第 ${index + 1} 个视频选项", Modifier.size(20.dp))
                            }
                            CompactGlassPopover(open, backdrop, onDismiss = { open = false }, actionNavigation = true) {
                                if (position != null || playing) CompactMenuAction(Icons.Outlined.Replay, "从头播放") {
                                    open = false
                                    play(index, fromStart = true)
                                }
                                CompactMenuAction(Icons.Outlined.FolderOpen, "重新选择原文件") {
                                    open = false
                                    choose(file)
                                }
                                if (position != null && !playing) CompactMenuAction(Icons.Outlined.History, "清除本机进度") {
                                    open = false
                                    if (!controller.state.value.resolving && current === store.queue.value &&
                                        store.positions.value[file.key] == position &&
                                        controller.playingLocalQueue?.file(controller.state.value.selectedEpisodeId)?.key != file.key) {
                                        store.save(file.key, 0L)
                                        cleared = file.key to position
                                        message = "已清除这个视频的本机进度。"
                                        undo = null
                                    }
                                }
                                CompactMenuAction(Icons.Outlined.RemoveCircleOutline, "从本次列表移除") {
                                    open = false
                                    val remaining = current.files.filterNot { it === file }
                                    apply(remaining.takeIf { it.isNotEmpty() }?.let(::LocalAnimeQueue),
                                        "已移除第 ${index + 1} 个视频，原文件保留。")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AnimeLocalQueueRail(queue: LocalAnimeQueue, episode: AnimeEpisode?, positions: Map<String, Long>,
    active: Boolean, onEpisode: (AnimeEpisode) -> Unit, onClose: (() -> Unit)?, modifier: Modifier = Modifier) {
    val current = queue.detail.episodes.indexOfFirst { it.id == episode?.id }
    val list = rememberLazyListState()
    LaunchedEffect(queue, current, active) {
        if (active && current >= 0 && !list.isScrollInProgress && list.layoutInfo.visibleItemsInfo.none { it.index == current })
            list.requestScrollToItem((current - 1).coerceAtLeast(0))
    }
    Column(modifier.motionInputGate(active)) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("本机视频 · ${queue.files.size}", Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (current >= 0) MotionTextButton({ list.requestScrollToItem(current) },
                enabled = active, modifier = Modifier.heightIn(min = 48.dp)) { Text("定位") }
            if (onClose != null) MotionIconButton(onClose, Modifier.size(48.dp), tooltip = "关闭选集") {
                Icon(Icons.Outlined.Close, "关闭选集", Modifier.size(18.dp))
            }
        }
        AnimeScrollableList(Modifier.fillMaxWidth().weight(1f), state = list, userScrollEnabled = active,
            contentPadding = PaddingValues(bottom = 12.dp, start = 4.dp, end = 6.dp)) {
            itemsIndexed(queue.files, key = { _, file -> file.key }) { index, file ->
                LocalVideoRow(file, index, positions[file.key], index == current, active && (index != current || onClose != null),
                    { if (index == current) onClose?.invoke() else onEpisode(queue.detail.episodes[index]) })
            }
        }
    }
}

@Composable
private fun LocalVideoRow(file: LocalAnimeFile, index: Int, position: Long?, selected: Boolean,
    active: Boolean, open: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember(file.key) { MutableInteractionSource() }
    val action = when {
        selected -> "当前播放"
        position == LOCAL_VIDEO_FINISHED -> "已看完"
        position != null && position > 0 -> "续播 · ${animeTime(position)}"
        else -> null
    }
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(if (selected) colors.primary.copy(alpha = .10f) else androidx.compose.ui.graphics.Color.Transparent)
        .semantics(mergeDescendants = true) { this.selected = selected }
        .clickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = when {
                selected -> "返回当前播放"
                position != null && position > 0 -> "继续播放"
                else -> "播放本机视频"
            }, onClick = open)
        .motionPress(interaction, active, pressedScale = .985f)
        .padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp), tint = colors.primary)
            else Text((index + 1).toString(), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(file.label.substringAfterLast('/'), style = MaterialTheme.typography.titleSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            val folder = file.label.substringBeforeLast('/', "").substringAfterLast('/').takeIf { it.isNotEmpty() }
            Text(listOfNotNull(action, animeDownloadBytes(file.size), folder).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = if (selected) colors.primary else colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
