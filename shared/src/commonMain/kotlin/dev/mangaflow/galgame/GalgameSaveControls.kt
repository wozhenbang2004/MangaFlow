package dev.mangaflow.galgame

import dev.mangaflow.ui.motion.MotionCheckOption
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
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
internal fun GalSaveControls(game: GalGame, library: GalGameLibrary, enabled: Boolean) {
    if (!galSaveBackupsAvailable) return
    val scope = rememberCoroutineScope()
    val starting = library.isStarting(game.id)
    val running = game.id in library.activeSessions
    val automaticBackupRunning = running && library.activeSaveGame == game.id
    var mutating by remember(game.id) { mutableStateOf(false) }
    val allowed = enabled && !mutating && !starting && !running && library.activeSaveGame == null
    var backupsExpanded by rememberSaveable(game.id) { mutableStateOf(false) }
    var pending by remember(game.id, game.saveFolderUri, backupsExpanded, allowed) { mutableStateOf<GalSaveBackup?>(null) }
    var exportId by remember(game.id) { mutableStateOf<String?>(null) }
    var feedback by remember(game.id) { mutableStateOf("") }
    var failed by remember(game.id) { mutableStateOf(false) }
    var backups by remember(game.id) { mutableStateOf<List<GalSaveBackup>>(emptyList()) }
    suspend fun refresh() { backups = library.saveBackups(game.id) }

    fun perform(success: String, action: suspend () -> Unit) {
        if (!allowed || mutating) return
        mutating = true
        scope.launch {
            failed = false
            feedback = ""
            try {
                action()
                feedback = success
                try {
                    refresh()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                    backups = emptyList()
                    feedback = "$success 备份列表暂时无法刷新，请重新展开存档管理。"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failed = true
                feedback = failure.message?.take(175) ?: "处理存档失败。"
            } finally {
                mutating = false
            }
        }
    }

    LaunchedEffect(game.id, backupsExpanded, running, automaticBackupRunning) {
        if (backupsExpanded && !automaticBackupRunning) try {
            refresh()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
            backups = emptyList()
            feedback = "暂时无法读取备份记录。"
        }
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
    MotionTextButton(onClick = {
        backupsExpanded = !backupsExpanded
        feedback = ""
    }, enabled = !mutating) { Text(if (backupsExpanded) "收起存档管理" else "管理存档") }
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
    GalCloudSaveControls(game, library, enabled = allowed, refreshLocal = ::refresh)
    if (feedback.isNotBlank()) Text(feedback,
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    for (backup in backups) {
        val date = remember(backup.createdAt) { formatInstantMillis(backup.createdAt, "yyyy-MM-dd HH:mm:ss") }
        val source = backup.sourceTitle?.let { " · $it" }.orEmpty()
        Text("$date · ${backup.fileCount} 个文件" + if (backup.preRestore) " · 恢复前" else source,
            style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = { pending = backup }, enabled = allowed && selectedFolder != null) { Text("恢复") }
            MotionTextButton(onClick = {
                exportId = backup.id
                val safeTitle = game.title.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(60)
                val timestamp = formatInstantMillis(backup.createdAt, "yyyyMMdd-HHmmss")
                export.launch("${safeTitle.ifBlank { "galgame" }}-$timestamp.zip")
            }, enabled = allowed) { Text("导出 ZIP") }
        }
        if (pending == backup && selectedFolder != null) {
            Text("请先关闭游戏和运行器。要用 $date 的备份恢复当前存档目录吗？现有存档会先另存为备份。")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionButton(onClick = {
                    pending = null
                    perform("已恢复所选备份。") { library.restoreSaveBackup(game.id, backup.id, selectedFolder) }
                }, enabled = allowed) { Text("确认恢复") }
                MotionTextButton(onClick = { pending = null }) { Text("取消") }
            }
        }
    }
}
