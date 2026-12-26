package dev.mangaflow.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import dev.mangaflow.storage.ChapterPreparationPhase
import dev.mangaflow.storage.ChapterPreparationState
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadCommandResult
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

internal enum class QueueCommand(val label: String) { PAUSE("暂停"), RESUME("继续"), RETRY("重试") }

internal data class QueueAcknowledgement(val pending: Int, val accepted: Int = 0, val saved: Int = 0,
    val failed: Int = 0, val removed: Int = 0, val cancelled: Int = 0, val firstFailure: DownloadEntry? = null)

internal class DownloadQueueRequest(val command: QueueCommand, private val targets: List<DownloadEntry>,
    preparations: List<ChapterPreparationState>, unavailable: Int,
    private val commands: Map<String, Deferred<DownloadCommandResult>>, useLatestRoute: Boolean) {
    val total = targets.size + unavailable
    val action = if (useLatestRoute) "按当前线路${command.label}" else command.label
    val single = targets.singleOrNull()?.takeIf { total == 1 }

    // Keep partial receipts on the request across a temporary pane change.
    var receipt by mutableStateOf(QueueAcknowledgement(targets.size, removed = unavailable))
        private set
    private val settled = mutableSetOf<String>()
    private val fallback = targets.asSequence().filterNot { it.id in commands }
        .associateByTo(mutableMapOf<String, DownloadEntry>(), DownloadEntry::id)
    private val priorPreparations = if (fallback.isEmpty()) emptyMap() else preparations.asSequence()
        .filter { it.refreshingEntryId?.let(fallback::containsKey) == true }.associateBy { it.refreshingEntryId }

    // All updates run on the composition dispatcher. Each acknowledgement contributes once.
    private fun settle(entry: DownloadEntry, outcome: DownloadCommandResult) {
        if (!settled.add(entry.id)) return
        val old = receipt
        val pending = old.pending - 1
        receipt = when (outcome) {
            DownloadCommandResult.ACCEPTED -> old.copy(pending = pending, accepted = old.accepted + 1)
            DownloadCommandResult.SAVED -> old.copy(pending = pending, saved = old.saved + 1)
            DownloadCommandResult.FAILED -> old.copy(pending = pending, failed = old.failed + 1,
                firstFailure = old.firstFailure ?: entry)
            DownloadCommandResult.CHANGED -> old.copy(pending = pending, removed = old.removed + 1)
            DownloadCommandResult.CANCELLED -> old.copy(pending = pending, cancelled = old.cancelled + 1)
        }
    }

    suspend fun observe(current: () -> Pair<Map<String, DownloadEntry>, List<ChapterPreparationState>>) = coroutineScope {
        if (receipt.pending == 0) return@coroutineScope
        for (entry in targets) {
            val command = commands[entry.id] ?: continue
            if (entry.id in settled) continue
            launch {
                val outcome = try { command.await() }
                catch (cancel: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    DownloadCommandResult.CANCELLED
                } catch (_: Exception) { DownloadCommandResult.FAILED }
                settle(entry, outcome)
            }
        }
        if (fallback.isNotEmpty()) snapshotFlow { current() }.first { (entries, preparations) ->
            // Legacy callbacks have no Deferred. Only their outstanding tasks require directory observation.
            val latest = preparations.asSequence().filter { it.refreshingEntryId?.let(fallback::containsKey) == true }
                .associateBy { it.refreshingEntryId }
            val iterator = fallback.values.iterator()
            while (iterator.hasNext()) {
                val original = iterator.next()
                val now = entries[original.id]
                val preparation = latest[original.id]
                val outcome = when {
                    now == null || !sameDownloadTask(original, now) -> DownloadCommandResult.CHANGED
                    now.status == DownloadStatus.COMPLETED -> DownloadCommandResult.SAVED
                    command == QueueCommand.PAUSE && now.status == DownloadStatus.PAUSED -> DownloadCommandResult.ACCEPTED
                    command != QueueCommand.PAUSE && !now.needsSourceRefresh &&
                        (now.status == DownloadStatus.QUEUED || now.status == DownloadStatus.RUNNING ||
                            now.status == DownloadStatus.WAITING) -> DownloadCommandResult.ACCEPTED
                    now.status == DownloadStatus.FAILED && (original.status != DownloadStatus.FAILED ||
                        now.error != original.error || now.progress != original.progress) -> DownloadCommandResult.FAILED
                    command != QueueCommand.PAUSE && preparation?.phase == ChapterPreparationPhase.FAILED &&
                        preparation.manga.id == original.manga.id && preparation.chapter.id == original.chapter.id &&
                        preparation != priorPreparations[original.id] -> DownloadCommandResult.FAILED
                    else -> continue
                }
                settle(original, outcome)
                iterator.remove()
            }
            fallback.isEmpty()
        }
        Unit
    }
}

internal fun sameDownloadTask(a: DownloadEntry, b: DownloadEntry): Boolean = a.id == b.id && a.createdAt == b.createdAt &&
    a.manga.id == b.manga.id && a.manga.sourceId == b.manga.sourceId && a.chapter.id == b.chapter.id

/** A single receipt per explicit group action; grade the exact captured tasks against the store. */
@Composable
internal fun DownloadQueueFeedback(request: DownloadQueueRequest, entries: Map<String, DownloadEntry>,
    preparations: List<ChapterPreparationState>, failureAction: ((DownloadEntry) -> Unit)?, onDismiss: () -> Unit) {
    val latestEntries by rememberUpdatedState(entries)
    val latestPreparations by rememberUpdatedState(preparations)
    val latestDismiss by rememberUpdatedState(onDismiss)
    val access = LocalPlatformAccessibilityPreferences.current
    val pointer = remember { MutableInteractionSource() }
    val hovered by pointer.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    val result = request.receipt
    var waitingDetails by remember(request) { mutableStateOf(false) }
    LaunchedEffect(request, result.pending > 0) {
        if (result.pending > 0) {
            delay(6_500L)
            waitingDetails = true
        }
    }
    LaunchedEffect(request) {
        request.observe { latestEntries to latestPreparations }
    }
    val completed = result.pending == 0
    val motion = LocalMotionEnabled.current
    val receipt = remember(request) { Animatable(if (completed) 1f else 0f) }
    LaunchedEffect(request, completed, motion) {
        if (completed && motion) receipt.animateTo(1f, tween(MangaMotion.Enter))
        else receipt.snapTo(if (completed) 1f else 0f)
    }
    val settledCleanly = completed && result.failed == 0 && result.removed == 0 && result.cancelled == 0
    LaunchedEffect(request, settledCleanly, hovered, focused, access.touchExploration) {
        if (settledCleanly && !hovered && !focused && !access.touchExploration) {
            delay(4_500L)
            latestDismiss()
        }
    }
    val total = request.total
    val done = total - result.pending
    val colors = MaterialTheme.colorScheme
    val signal = when {
        result.failed > 0 -> ManagementSignal.ATTENTION
        result.pending > 0 && done > 0 -> ManagementSignal.WORKING
        result.pending > 0 -> ManagementSignal.QUEUED
        result.cancelled > 0 -> ManagementSignal.CANCELLED
        result.removed > 0 -> ManagementSignal.INFORMATION
        else -> ManagementSignal.COMPLETE
    }
    val accent = when (signal) {
        ManagementSignal.COMPLETE -> mangaStatusColors().success
        ManagementSignal.ATTENTION -> colors.error
        else -> colors.primary
    }
    val detail = buildList {
        if (result.accepted > 0) add(if (request.command == QueueCommand.PAUSE) "已暂停 ${result.accepted} 话" else "已恢复调度 ${result.accepted} 话")
        if (result.saved > 0) add("已下载完成 ${result.saved} 话")
        if (result.failed > 0) add("失败 ${result.failed} 话")
        if (result.cancelled > 0) add("已取消 ${result.cancelled} 话")
        if (result.removed > 0) add("任务已变更 ${result.removed} 话")
        if (result.pending > 0) add(when {
            request.command == QueueCommand.PAUSE && waitingDetails -> "正在等待 ${result.pending} 话停止写入"
            request.command == QueueCommand.PAUSE -> "正在暂停 ${result.pending} 话"
            waitingDetails -> "${result.pending} 话尚未回应，可查看任务详情"
            else -> "等待队列确认 ${result.pending} 话"
        })
    }.joinToString(" · ")
    val outcome = when {
        result.pending > 0 && total > 1 -> "已核对 $done/$total"
        result.pending > 0 -> "等待确认"
        result.failed > 0 || result.removed > 0 || result.cancelled > 0 -> "请核对"
        else -> "队列已确认"
    }
    val announcement = when {
        result.pending == 0 -> detail
        result.failed > 0 -> "部分操作失败，其余等待确认"
        waitingDetails -> "仍在等待队列确认"
        else -> "等待队列确认"
    }
    Surface(modifier = Modifier.widthIn(max = 480.dp).hoverable(pointer)
        .onFocusChanged { focused = it.hasFocus }.focusGroup(), shape = RoundedCornerShape(14.dp),
        color = colors.surfaceContainerHigh, tonalElevation = 0.dp, shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 14.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(36.dp).drawBehind {
                val radius = size.minDimension / 2f
                drawCircle(accent.copy(alpha = .11f), radius * .84f)
                if (motion && completed) {
                    val amount = receipt.value
                    drawCircle(accent.copy(alpha = .54f * (1f - amount)), radius * (.52f + .42f * amount),
                        style = Stroke(2.dp.toPx()))
                }
            }, contentAlignment = Alignment.Center) {
                if (settledCleanly) DownloadCheckMark({ if (motion) receipt.value else 1f }, accent, Modifier.size(22.dp))
                else ManagementStatusMark(signal)
            }
            Column(Modifier.weight(1f, fill = false).padding(vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(mangaNumberText("${request.action} $total 话 · $outcome"), Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                    stateDescription = announcement
                }, style = MaterialTheme.typography.labelLarge)
                val context = result.firstFailure ?: request.single
                if (context != null) {
                    val prefix = if (total > 1) "首个失败 · " else ""
                    Text("$prefix${context.manga.title} · ${context.chapter.title}", style = MaterialTheme.typography.bodySmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                }
                Text(mangaNumberText(detail), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (failureAction != null && result.firstFailure != null && completed) {
                    MotionTextButton(onClick = { failureAction(result.firstFailure) },
                        modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text("查看失败任务")
                    }
                } else if (completed && result.failed > 0) {
                    Text("请在“失败”分类中核对最新任务状态", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
                if (total > 1 && result.pending > 0) ManagementProgressTrack(done.toFloat() / total, "已核对的操作",
                    accent, Modifier.fillMaxWidth().height(2.dp))
            }
            MotionIconButton(onClick = onDismiss, modifier = Modifier.size(48.dp), tooltip = "收起操作结果") {
                Icon(Icons.Outlined.Close, "收起操作结果", Modifier.size(15.dp))
            }
        }
    }
}
