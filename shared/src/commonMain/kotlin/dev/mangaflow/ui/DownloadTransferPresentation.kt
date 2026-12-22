package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadPhase
import dev.mangaflow.storage.DownloadQueueSnapshot
import dev.mangaflow.storage.DownloadStatus
import kotlinx.coroutines.delay

@Composable
internal fun downloadStatusColor(status: DownloadStatus): Color {
    val colors = mangaStatusColors()
    return when (status) {
        DownloadStatus.COMPLETED -> colors.success
        DownloadStatus.RUNNING -> colors.activity
        DownloadStatus.FAILED -> colors.error
        DownloadStatus.WAITING, DownloadStatus.QUEUED -> colors.waiting
        DownloadStatus.PAUSED -> colors.neutral
    }
}

/** A visible row owns its clock; byte updates never restart a tab or a layout animation. */
@Composable
internal fun downloadObservationTime(entries: List<DownloadEntry>, active: Boolean): Long {
    val ticking = active && entries.any {
        it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.WAITING ||
            it.status == DownloadStatus.QUEUED
    }
    val now by produceState(wallTimeMillis(), ticking) {
        value = wallTimeMillis()
        while (ticking) { delay(1_000L); value = wallTimeMillis() }
    }
    return now
}

private fun DownloadEntry.hasObservedDownloadPage(): Boolean =
    progress.activePages > 0 && downloadDisplayStatus(this) == DownloadStatus.RUNNING

internal fun downloadObservedEntry(entries: List<DownloadEntry>): DownloadEntry? =
    entries.firstOrNull { it.status == DownloadStatus.RUNNING && it.hasObservedDownloadPage() }
        // A reader can be transferring a shared page before this chapter's worker starts.
        ?: entries.firstOrNull { it.hasObservedDownloadPage() }
        ?: entries.firstOrNull { it.status == DownloadStatus.RUNNING }
        ?: entries.firstOrNull { it.status == DownloadStatus.WAITING }
        ?: entries.firstOrNull { it.status == DownloadStatus.FAILED }
        ?: entries.firstOrNull { it.status == DownloadStatus.QUEUED }
        ?: entries.firstOrNull { it.status == DownloadStatus.PAUSED }
        ?: entries.firstOrNull()

/** These are display categories, never a reason to enable or dispatch a download command. */
internal fun downloadDisplayStatus(entry: DownloadEntry): DownloadStatus = when (entry.status) {
    DownloadStatus.QUEUED, DownloadStatus.WAITING, DownloadStatus.RUNNING -> when {
        // A reader can also transfer a page while the chapter's worker is waiting for a slot.
        entry.progress.activePages > 0 -> DownloadStatus.RUNNING
        entry.status == DownloadStatus.WAITING || entry.progress.phase == DownloadPhase.WAITING ||
            entry.progress.waitingReason != null -> DownloadStatus.WAITING
        else -> entry.status
    }
    else -> entry.status
}

internal data class DownloadActivityCounts(val running: Int = 0, val queued: Int = 0, val waiting: Int = 0)

/** Only a sample from a row still matching its captured directory entry can affect the visible count. */
internal fun downloadActivityCounts(activeEntries: List<DownloadEntry>, snapshot: DownloadQueueSnapshot): DownloadActivityCounts {
    var running = 0
    var queued = 0
    var waiting = 0
    for (captured in activeEntries) when (downloadDisplayStatus(snapshot.progressFor(captured))) {
        DownloadStatus.RUNNING -> running++
        DownloadStatus.QUEUED -> queued++
        DownloadStatus.WAITING -> waiting++
        else -> Unit
    }
    return DownloadActivityCounts(running, queued, waiting)
}

internal fun downloadDisplayStatusLabel(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> "排队中"
    DownloadStatus.RUNNING -> "进行中"
    DownloadStatus.WAITING -> "等待恢复"
    DownloadStatus.PAUSED -> "已暂停"
    DownloadStatus.COMPLETED -> "已保存"
    DownloadStatus.FAILED -> "下载失败"
}

internal fun downloadTransferDetail(entry: DownloadEntry): String? {
    val progress = entry.progress
    return when (downloadDisplayStatus(entry)) {
        DownloadStatus.COMPLETED, DownloadStatus.PAUSED, DownloadStatus.QUEUED -> null
        DownloadStatus.FAILED -> progress.failureReason?.label
        DownloadStatus.WAITING -> progress.waitingReason?.label
        DownloadStatus.RUNNING -> when {
            progress.activePages > 1 && progress.phase == DownloadPhase.TRANSFERRING ->
                "${progress.activePages} 页处理中"
            progress.pageIndex != null && when (progress.phase) {
                DownloadPhase.TRANSFERRING, DownloadPhase.VERIFYING, DownloadPhase.COMMITTING -> true
                else -> false
            } -> "第 ${progress.pageIndex + 1} 页 · ${progress.phase.label}"
            progress.phase == DownloadPhase.QUEUED -> "等待页面任务"
            else -> progress.phase.label
        }
    }
}

internal fun downloadRetryLabel(entry: DownloadEntry, now: Long): String? {
    if (downloadDisplayStatus(entry) != DownloadStatus.WAITING) return null
    val retryAt = entry.progress.retryAt ?: return null
    val remaining = ((retryAt - now + 999L) / 1_000L).coerceAtLeast(0L)
    return if (remaining > 0L) "${remaining} 秒后重试" else "等待调度"
}

internal fun downloadElapsedLabel(entry: DownloadEntry, now: Long): String? {
    val status = downloadDisplayStatus(entry)
    val progress = entry.progress
    if (status != DownloadStatus.RUNNING && status != DownloadStatus.WAITING && status != DownloadStatus.QUEUED) return null
    if (progress.phase == DownloadPhase.VERIFYING || progress.phase == DownloadPhase.COMMITTING) return null
    val phaseAt = progress.phaseStartedAt
    val progressedAt = progress.lastProgressAt?.takeIf {
        status == DownloadStatus.RUNNING && progress.phase == DownloadPhase.TRANSFERRING && it >= phaseAt
    }
    val since = progressedAt ?: phaseAt.takeIf { it > 0L } ?: return null
    val elapsed = (now - since).coerceAtLeast(0L) / 1_000L
    if (elapsed < 8L) return null
    return if (progressedAt != null) "距上次进展 ${elapsed} 秒" else "当前状态已持续 ${elapsed} 秒"
}

internal fun downloadTransferPhaseLabel(entry: DownloadEntry, now: Long): String =
    listOfNotNull(downloadDisplayStatusLabel(downloadDisplayStatus(entry)), downloadTransferDetail(entry),
        downloadRetryLabel(entry, now) ?: downloadElapsedLabel(entry, now)).joinToString(" · ")

internal fun downloadTransferByteLabel(entry: DownloadEntry, now: Long): String {
    val observed = entry.progress
    val bytes = observed.receivedBytes.coerceAtLeast(0L)
    val receiving = downloadDisplayStatus(entry) == DownloadStatus.RUNNING && observed.activePages > 0
    if (bytes == 0L && !receiving) return ""
    val expected = observed.expectedBytes?.takeIf { it > 0L && observed.activePages == 1 }
    val received = if (expected != null) downloadBytes(bytes) + " / " + downloadBytes(expected)
        else if (receiving && observed.activePages == 1) "已接收 " + downloadBytes(bytes) + " · 大小未知"
        else "已接收 " + downloadBytes(bytes)
    val speed = observed.bytesPerSecond?.takeIf { it > 0L && receiving &&
        observed.phase == DownloadPhase.TRANSFERRING &&
        observed.lastProgressAt?.let { at -> now - at in 0L..4_000L } == true }
    return received + (speed?.let { " · " + downloadBytes(it) + "/s" } ?: "")
}

/** Only one active page with a measured length can report a byte percentage. */
internal fun downloadCurrentPageFraction(entries: List<DownloadEntry>): Float? {
    val observed = entries.singleOrNull { it.hasObservedDownloadPage() }?.progress ?: return null
    val total = observed.expectedBytes?.takeIf { it > 0L && observed.activePages == 1 } ?: return null
    return (observed.receivedBytes.toDouble() / total).toFloat().coerceIn(0f, 1f)
}
