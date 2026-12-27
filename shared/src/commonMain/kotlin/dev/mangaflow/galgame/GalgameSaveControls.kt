package dev.mangaflow.galgame

import dev.mangaflow.ui.motion.MotionCheckOption
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.key
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.DiscoveryHeading
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.rememberFolderPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun GalLastPlaySummary(game: GalGame, library: GalGameLibrary, enabled: Boolean) {
    val live = library.runningGame(game.id)
    if (live != null) {
        Text("本次运行 ${rememberGalElapsed(live.elapsedMillis)} · 收起窗口后继续计时",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
    if (game.id in library.failedPlaytimes) {
        val scope = rememberCoroutineScope()
        var retrying by remember(game.id) { mutableStateOf(false) }
        Text("游玩时长尚未写入，请检查剩余空间。", color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall)
        MotionTextButton(onClick = {
            retrying = true
            scope.launch {
                try {
                    if (!library.retryPlaytimes()) PlatformNotices.show("仍未写入游玩时长，请检查磁盘空间和写入权限。")
                } finally { retrying = false }
            }
        }, enabled = !retrying && enabled) { Text(if (retrying) "正在写入…" else "重试保存游玩时长") }
    } else library.lastPlayLabel(game)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalSaveControls(game: GalGame, library: GalGameLibrary, enabled: Boolean, initiallyExpanded: Boolean = false) {
    if (!galSaveBackupsAvailable) return
    val scope = rememberCoroutineScope()
    val starting = library.isStarting(game.id)
    val running = game.id in library.activeSessions
    val automaticBackupRunning = running && library.activeSaveGame == game.id
    var mutating by remember(game.id) { mutableStateOf(false) }
    val allowed = enabled && !mutating && !starting && !running && library.activeSaveGame == null
    var backupsExpanded by rememberSaveable(game.id) { mutableStateOf(initiallyExpanded) }
    var exportId by remember(game.id) { mutableStateOf<String?>(null) }
    var feedback by remember(game.id) { mutableStateOf("") }
    var failed by remember(game.id) { mutableStateOf(false) }
    var inventory by remember(game.id) { mutableStateOf<GalSaveInventory?>(null) }
    var reading by remember(game.id) { mutableStateOf(false) }
    var readFailed by remember(game.id) { mutableStateOf(false) }
    var generation by remember(game.id) { mutableStateOf(0) }
    var filter by rememberSaveable(game.id) { mutableStateOf(0) }
    var page by rememberSaveable(game.id) { mutableStateOf(0) }
    var focusedBackup by remember(game.id, backupsExpanded) { mutableStateOf<String?>(null) }
    var reveal by remember(game.id, backupsExpanded) { mutableStateOf<String?>(null) }
    suspend fun refresh() {
        val request = ++generation
        reading = true
        try {
            val fresh = library.saveBackups(game.id)
            if (request != generation) return
            if (fresh.backups.firstOrNull()?.id != inventory?.backups?.firstOrNull()?.id) {
                if (inventory != null) {
                    filter = 0
                    page = 0
                }
            }
            inventory = fresh
            readFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A failed list read must not overwrite a successful cloud upload or import result.
            if (request == generation) readFailed = true
        } finally {
            if (request == generation) reading = false
        }
    }

    fun perform(success: String, action: suspend () -> Unit) {
        if (!allowed || mutating) return
        mutating = true
        scope.launch {
            failed = false
            feedback = ""
            try {
                try {
                    action()
                    feedback = success
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    failed = true
                    feedback = failure.message?.take(175) ?: "处理存档失败。"
                }
                // Even a failed replacement may have successfully published a safety snapshot.
                refresh()
            } finally {
                mutating = false
            }
        }
    }

    LaunchedEffect(game.id, backupsExpanded, running, automaticBackupRunning) {
        if (backupsExpanded && !automaticBackupRunning) refresh()
    }
    val folderPicker = rememberFolderPicker { uri ->
        if (uri != null) perform("已保存存档目录。") { library.setSaveFolder(game.id, uri) }
    }
    val import = rememberGalBackupImportPicker { uri ->
        if (uri != null) perform("备份已导入。选择「恢复」才会修改当前存档。") { library.importSaveBackup(game.id, uri) }
    }
    val export = rememberGalBackupExportPicker { uri ->
        val id = exportId
        exportId = null
        if (uri != null && id != null) perform("备份已导出。") { library.exportSaveBackup(game.id, id, uri) }
    }

    Spacer(Modifier.height(6.dp))
    GalLastPlaySummary(game, library, enabled)
    if (game.playtimeMillis > 0L && game.showsRequest(GalRecentScope.ALL)) {
        Text("累计游玩 ${galTrackedTime(game.playtimeMillis)}", style = MaterialTheme.typography.bodySmall)
    }
    val activity = when {
        mutating -> "正在处理存档…"
        starting -> "正在启动游戏"
        automaticBackupRunning -> "正在自动备份存档"
        running && library.runningGame(game.id) == null -> "正在结算本次游玩"
        running -> "请先在游戏中存档并退出，再管理备份。"
        else -> null
    }
    if (activity != null) Text(activity, style = MaterialTheme.typography.bodySmall)
    if (!initiallyExpanded) MotionTextButton(onClick = {
        backupsExpanded = !backupsExpanded
        feedback = ""
    }, enabled = !mutating && library.activeSaveGame != game.id) { Text(if (backupsExpanded) "收起存档管理" else "管理存档") }
    if (!backupsExpanded) return
    val selectedFolder = game.saveFolderUri
    if (selectedFolder != null) Text(selectedFolder, style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionTextButton(onClick = { folderPicker.launch(null) }, enabled = allowed) {
            Text(if (selectedFolder == null) "选择专用存档目录" else "更换存档目录")
        }
        MotionTextButton(onClick = { perform("存档已备份。") { library.createSaveBackup(game.id) } },
            enabled = allowed && selectedFolder != null) { Text("备份当前存档") }
        MotionTextButton(onClick = { import.launch() }, enabled = allowed) { Text("导入存档 ZIP") }
    }
    if (platformKind == PlatformKind.DESKTOP) {
        MotionCheckOption("本地进程退出时自动备份", game.autoSnapshotOnExit, enabled = allowed && selectedFolder != null) { enable ->
            perform(if (enable) "已开启退出后自动备份。" else "已关闭退出后自动备份。") {
                library.setAutoSnapshotOnExit(game.id, enable)
            }
        }
        library.autoSnapshotFailures[game.id]?.let { reason ->
            Text("上次自动备份失败。$reason", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (feedback.isNotBlank()) Text(feedback,
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)

    val backups = inventory?.backups.orEmpty()
    val skipped = inventory?.unreadable ?: 0
    val canSelect = allowed && !reading && !readFailed
    val counts = remember(backups) { listOf(backups.size, backups.count { it.sourceTitle != null }, backups.count { it.preRestore }) }
    val filtered = remember(backups, filter) {
        when (filter) {
            1 -> backups.filter { it.sourceTitle != null }
            2 -> backups.filter { it.preRestore }
            else -> backups
        }
    }
    val pages = ((filtered.size + 5) / 6).coerceAtLeast(1)
    val current = page.coerceIn(0, pages - 1)
    val visible = remember(filtered, current) { filtered.subList(current * 6, minOf((current + 1) * 6, filtered.size)) }
    var pending by remember(game, backupsExpanded, canSelect, filter, current, inventory) { mutableStateOf<GalSaveBackup?>(null) }

    fun showLocalBackup(id: String): Boolean {
        val index = inventory?.backups?.indexOfFirst { it.id == id } ?: -1
        if (index < 0 || readFailed || reading) return false
        pending = null
        filter = 0
        page = index / 6
        focusedBackup = id
        reveal = id
        return true
    }

    DiscoveryHeading("本机备份", detail = if (inventory == null) null else "${backups.size} 份") {
        MotionTextButton(onClick = { scope.launch { refresh() } }, enabled = !reading && !mutating && !automaticBackupRunning) {
            Text(when {
                reading -> "读取中"
                readFailed || skipped > 0 -> "重试读取"
                else -> "刷新"
            })
        }
    }
    if (readFailed) Text(if (inventory == null) "暂时无法读取备份，请重试。" else "读取失败，以下为上次结果。刷新后可继续操作。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    else if (skipped > 0) Text("另有 $skipped 份备份记录无法读取，已保留原文件。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    if (filter != 0 || counts[1] > 0 || counts[2] > 0) {
        CollectionTabs(listOf("全部", "导入", "恢复前"), filter, { chosen ->
            if (filter != chosen) {
                filter = chosen
                page = 0
            }
        }, Modifier.fillMaxWidth(), enabled = !mutating, counts = counts, unit = "份")
    }
    if (filtered.isEmpty() && inventory != null && !readFailed && !reading) {
        Text(if (filter == 0) "暂无可用备份，可备份当前目录或导入存档 ZIP。" else "此分类下暂无备份。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    for (backup in visible) key(backup.id) {
        val date = remember(backup.createdAt) { formatInstantMillis(backup.createdAt, "yyyy-MM-dd HH:mm:ss") }
        val source = backup.sourceTitle
        val empty = backup.fileCount == 0
        val details = listOfNotNull(
            "云端导入".takeIf { backup.cloudVersionKey != null },
            "恢复前".takeIf { backup.preRestore },
            if (empty) "空目录" else "${backup.fileCount} 个文件",
            backup.payloadBytes?.let(::galTransferAmount),
        ).joinToString(" · ")
        if (focusedBackup == backup.id) {
            val requester = remember { BringIntoViewRequester() }
            LaunchedEffect(reveal) {
                if (reveal == backup.id) {
                    withFrameNanos { }
                    requester.bringIntoView()
                    if (reveal == backup.id) reveal = null
                }
            }
            Text("已定位 · $date", Modifier.bringIntoViewRequester(requester),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        } else Text(date, style = MaterialTheme.typography.titleSmall)
        Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (source != null) {
            val added = if (backup.addedAt != backup.createdAt) formatInstantMillis(backup.addedAt, "MM-dd HH:mm") + " " else ""
            Text("${added}导入自《$source》", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val label = if (empty) "还原为空目录" else "恢复"
            MotionTextButton(onClick = { pending = backup }, enabled = canSelect && selectedFolder != null,
                modifier = Modifier.semantics { contentDescription = "$label · $date · $details" }) { Text(label) }
            MotionTextButton(onClick = {
                exportId = backup.id
                val safeTitle = game.title.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(60)
                val timestamp = formatInstantMillis(backup.createdAt, "yyyyMMdd-HHmmss")
                export.launch("${safeTitle.ifBlank { "galgame" }}-$timestamp.zip")
            }, enabled = canSelect, modifier = Modifier.semantics { contentDescription = "导出 ZIP · $date" }) { Text("导出 ZIP") }
        }
        if (pending == backup && selectedFolder != null) {
            Text("请退出游戏和运行器。将《${game.title}》的存档替换为 $date 的备份，当前目录会先另存一份。")
            Text("目标目录 · $selectedFolder", style = MaterialTheme.typography.bodySmall)
            if (source != null && !game.title.equals(source, ignoreCase = true))
                Text("来源作品名与本机记录不同，请核对版本和存档格式。", color = MaterialTheme.colorScheme.error)
            if (empty) Text("这份备份没有存档文件。恢复后，目标目录中的当前存档将全部移出。",
                color = MaterialTheme.colorScheme.error)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton(onClick = { pending = null }) { Text("取消") }
                MotionButton(onClick = {
                    pending = null
                    perform("已恢复所选备份，原目录已另存到「恢复前」。") {
                        library.restoreSaveBackup(game, backup)
                    }
                }, enabled = canSelect) { Text(if (empty) "确认还原为空目录" else "确认恢复") }
            }
        }
    }
    if (pages > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        MotionTextButton(onClick = { page = current - 1 }, enabled = !mutating && current > 0) { Text("上一页") }
        Text("${current + 1} / $pages", style = MaterialTheme.typography.labelLarge)
        MotionTextButton(onClick = { page = current + 1 }, enabled = !mutating && current + 1 < pages) { Text("下一页") }
    }
    GalCloudSaveControls(game, library, enabled = allowed, refreshLocal = ::refresh,
        backups = backups, canImport = canSelect && inventory != null, showLocalBackup = ::showLocalBackup)
}
