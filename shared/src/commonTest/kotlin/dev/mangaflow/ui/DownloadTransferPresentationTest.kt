package dev.mangaflow.ui

import dev.mangaflow.data.Chapter
import dev.mangaflow.data.Manga
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadFailureReason
import dev.mangaflow.storage.DownloadPhase
import dev.mangaflow.storage.DownloadProgress
import dev.mangaflow.storage.DownloadQueueSnapshot
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.DownloadWaitReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class DownloadTransferPresentationTest {
    @Test fun displayDistinguishesQueuePolicyWaitAndWork() {
        assertEquals("排队中", downloadTransferPhaseLabel(task(DownloadStatus.QUEUED), 0))
        val waiting = task(DownloadStatus.RUNNING, DownloadProgress(
            phase = DownloadPhase.WAITING, waitingReason = DownloadWaitReason.READING_PRIORITY))
        assertEquals(DownloadStatus.WAITING, downloadDisplayStatus(waiting))
        assertEquals("等待恢复 · 优先当前阅读", downloadTransferPhaseLabel(waiting, 0))
        val preparing = task(DownloadStatus.RUNNING, DownloadProgress(phase = DownloadPhase.PREPARING))
        assertEquals("进行中 · 核对本地图片", downloadTransferPhaseLabel(preparing, 0))
    }

    @Test fun observedPageWhileChapterWaitsIsStillActive() {
        val observing = task(DownloadStatus.WAITING, DownloadProgress(
            phase = DownloadPhase.TRANSFERRING, pageIndex = 2, activePages = 1))
        assertEquals(DownloadStatus.RUNNING, downloadDisplayStatus(observing))
        assertEquals("进行中 · 第 3 页 · 正在接收", downloadTransferPhaseLabel(observing, 0))
        assertEquals("已接收 0 B · 大小未知", downloadTransferByteLabel(observing, 0))
    }

    @Test fun terminalStatusDoesNotReportAnOldRetryOrActivePage() {
        val old = DownloadProgress(phase = DownloadPhase.FIRST_BYTE_WAIT, activePages = 1,
            waitingReason = DownloadWaitReason.NETWORK_RETRY, retryAt = 20_000, failureReason = DownloadFailureReason.TIMEOUT)
        assertEquals("已暂停", downloadTransferPhaseLabel(task(DownloadStatus.PAUSED, old), 0))
        assertEquals("已保存", downloadTransferPhaseLabel(task(DownloadStatus.COMPLETED, old), 0))
        assertEquals("下载失败 · 连接或传输超时", downloadTransferPhaseLabel(task(DownloadStatus.FAILED, old), 0))
    }

    @Test fun countdownAndElapsedKeepTheirOwnMeaning() {
        val waiting = task(DownloadStatus.WAITING, DownloadProgress(phase = DownloadPhase.WAITING,
            waitingReason = DownloadWaitReason.NETWORK_RETRY, retryAt = 14_001, phaseStartedAt = 1_000))
        assertEquals("3 秒后重试", downloadRetryLabel(waiting, 12_000))
        assertEquals("等待调度", downloadRetryLabel(waiting, 14_001))
        assertEquals("当前状态已持续 11 秒", downloadElapsedLabel(waiting, 12_000))
        val page = task(DownloadStatus.RUNNING, DownloadProgress(phase = DownloadPhase.TRANSFERRING,
            activePages = 1, phaseStartedAt = 10_000, lastProgressAt = 1_000))
        assertNull(downloadElapsedLabel(page, 12_000))
        assertEquals("距上次进展 10 秒", downloadElapsedLabel(
            page.copy(progress = page.progress.copy(lastProgressAt = 11_000)), 21_000))
        assertNull(downloadElapsedLabel(page.copy(progress = page.progress.copy(phase = DownloadPhase.COMMITTING)), 21_000))
    }

    @Test fun sameDirectoryStillCountsItsCurrentActiveSample() {
        val waiting = task(DownloadStatus.WAITING, DownloadProgress(phase = DownloadPhase.WAITING, generation = "same"))
        val other = task(DownloadStatus.RUNNING).copy(id = "unshown")
        val directory = DownloadQueueSnapshot(listOf(waiting, other))
        val picture = waiting.copy(progress = waiting.progress.copy(phase = DownloadPhase.TRANSFERRING, activePages = 2))
        val live = checkNotNull(directory.updated(picture, progressOnly = true))
        assertSame(directory.directory, live.directory)
        assertEquals(DownloadActivityCounts(waiting = 1), downloadActivityCounts(listOf(waiting), directory))
        assertEquals(DownloadActivityCounts(running = 1), downloadActivityCounts(listOf(waiting), live))
        assertEquals("2 页处理中", downloadTransferDetail(picture))
        val moreBytes = checkNotNull(live.updated(picture.copy(progress = picture.progress.copy(receivedBytes = 42)), progressOnly = true))
        assertEquals(downloadActivityCounts(listOf(waiting), live), downloadActivityCounts(listOf(waiting), moreBytes))
        val settled = checkNotNull(moreBytes.updated(waiting, progressOnly = true))
        assertEquals(DownloadActivityCounts(waiting = 1), downloadActivityCounts(listOf(waiting), settled))
    }

    @Test fun replacedTaskCannotSupplyOldDirectoryProgress() {
        val waiting = task(DownloadStatus.WAITING, DownloadProgress(phase = DownloadPhase.WAITING, generation = "old"))
        val replacement = waiting.copy(createdAt = 2, progress = waiting.progress.copy(generation = "new"))
        val next = DownloadQueueSnapshot(listOf(replacement))
        val sampled = checkNotNull(next.updated(replacement.copy(progress = replacement.progress.copy(
            phase = DownloadPhase.FIRST_BYTE_WAIT, activePages = 1)), progressOnly = true))
        assertEquals(DownloadActivityCounts(waiting = 1), downloadActivityCounts(listOf(waiting), sampled))
        assertEquals(DownloadActivityCounts(running = 1), downloadActivityCounts(listOf(replacement), sampled))
    }

    private fun task(status: DownloadStatus, progress: DownloadProgress = DownloadProgress()) = DownloadEntry(
        "sample", Manga("work", "作品", ""), Chapter("chapter", "第一话", 0), status,
        completedPages = 0, totalPages = 12, downloadedBytes = 0, createdAt = 1, progress = progress)
}
