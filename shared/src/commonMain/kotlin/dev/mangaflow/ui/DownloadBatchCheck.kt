package dev.mangaflow.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

internal class DownloadBatchCheck(val entries: List<DownloadEntry>)
private class FailedCheck(val entry: DownloadEntry, val detail: String)

/** Only inspects the captured, visible completions. An individual chapter's
 * own confirmation flow still owns all repair and queue changes. */
@Composable
internal fun DownloadCheckSheet(
    request: DownloadBatchCheck, store: DownloadStore, backdrop: HazeState,
    visible: Map<String, DownloadEntry>, onOpen: (DownloadEntry) -> Unit, onClose: () -> Unit,
) {
    val entries = request.entries
    var completed by remember(request) { mutableIntStateOf(0) }
    var running by remember(request) { mutableStateOf(true) }
    var inspected by remember(request) { mutableIntStateOf(0) }
    var confirmed by remember(request) { mutableLongStateOf(0L) }
    var readableOnly by remember(request) { mutableLongStateOf(0L) }
    var changed by remember(request) { mutableIntStateOf(0) }
    val failures = remember(request) { mutableStateListOf<FailedCheck>() }
    val latest by rememberUpdatedState(visible)
    val scope = rememberLazyListState()

    fun same(entry: DownloadEntry): Boolean {
        val current = latest[entry.id] ?: return false
        return current.status == DownloadStatus.COMPLETED && DownloadRunIdentity(entry).matches(current)
    }

    LaunchedEffect(request, running) {
        if (!running) return@LaunchedEffect
        while (completed < entries.size) {
            val entry = entries[completed]
            inspected = 0
            try {
                val report = if (!same(entry)) null else store.checkOfflineFiles(entry, false) { count, _ ->
                    withContext(Dispatchers.Main) { inspected = count }
                }
                currentCoroutineContext().ensureActive()
                if (report == null || !same(entry)) {
                    changed++
                } else {
                    confirmed += report.matched
                    readableOnly += (report.pages - report.missing - report.matched).coerceAtLeast(0)
                    if (report.missing > 0 || report.pages == 0) {
                        val detail = if (report.pages == 0) "未取得图片列表" else {
                            val sample = report.examples.take(3).joinToString("、")
                            val suffix = if (report.missing > 3) " 等" else ""
                            "${report.missing} 页需处理 · 第 $sample 页$suffix"
                        }
                        failures.add(FailedCheck(entry, detail))
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                failures.add(FailedCheck(entry, "读取未完成，可单独重新核对"))
            }
            completed++
            inspected = 0
            if (completed % 8 == 0) yield()
        }
        running = false
    }

    MotionBottomSheet(onDismissRequest = onClose, backdrop = backdrop, desktopWidth = 512.dp) { dismiss ->
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        val colors = MaterialTheme.colorScheme
        val current = entries.getOrNull(completed)
        val done = current == null
        val clean = completed - failures.size - changed
        val label = when {
            !done && running -> "核对离线文件"
            !done -> "已暂停核对"
            failures.isNotEmpty() -> "${failures.size} 话需处理"
            changed > 0 -> "已核对 $clean 话"
            else -> "${entries.size} 话核对完成"
        }
        Column(Modifier.fillMaxWidth().heightIn(max = minOf(668.dp, LocalMangaWindow.current.height * .82f))
            .padding(start = 16.dp, end = 10.dp, bottom = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                MotionIconButton({ running = false; dismiss() }, Modifier.size(48.dp), tooltip = "关闭核对") {
                    Icon(Icons.Outlined.Close, "关闭核对", Modifier.size(20.dp))
                }
            }
            if (current != null) {
                val total = current.totalPages.coerceAtLeast(1)
                val partial = (inspected.toFloat() / total).coerceIn(0f, 1f)
                ManagementProgressTrack((completed + partial) / entries.size, "离线核对进度", colors.primary,
                    Modifier.fillMaxWidth().padding(end = 8.dp).height(4.dp), interpolateSteps = false)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("已核对 $completed / ${entries.size} 话", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge)
                    MotionTextButton({ running = !running }, Modifier.heightIn(min = 48.dp)) {
                        Text(if (running) "暂停" else "继续")
                    }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                LazyColumn(Modifier.fillMaxWidth(), state = scope,
                    contentPadding = PaddingValues(end = 8.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (current != null) item("checking") {
                        Text("${current.manga.title} · ${current.chapter.title}", style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (running) "本话 $inspected / ${current.totalPages} 页" else "继续时会从本话第一页开始",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    item("counts") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (clean > 0 || changed > 0) Text(buildList {
                                if (clean > 0) add("$clean 话通过")
                                if (changed > 0) add("$changed 话已变化，已跳过")
                            }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                            if (confirmed > 0L) Text("$confirmed 页与保存时一致", style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant)
                            if (readableOnly > 0L) Text("$readableOnly 页没有原始校验值，只检查了图片可读性",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            if (current != null || failures.isNotEmpty()) Text(
                                if (current != null) "关闭会停止本次核对。文件和下载状态保持不变。"
                                else "打开章节详情可复核并选择修复方式。原图会保留。",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    items(failures, key = { it.entry.id }) { failure ->
                        val valid = same(failure.entry)
                        val interaction = remember { MutableInteractionSource() }
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp))
                            .preferencePointerSurface(interaction)
                            .clickable(interactionSource = interaction, indication = null, enabled = valid && done,
                                role = Role.Button, onClickLabel = "打开章节详情") {
                                if (accepts() && same(failure.entry)) onOpen(failure.entry)
                            }.motionPress(interaction, enabled = valid && done, pressedScale = .99f)
                            .padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${failure.entry.manga.title} · ${failure.entry.chapter.title}",
                                    style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(if (valid) failure.detail else "下载任务已变化，请重新选择",
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                            if (valid && done) Icon(Icons.AutoMirrored.Outlined.ArrowForward, null,
                                Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                }
                DesktopVerticalScrollbar(scope, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
            }
        }
    }
}
