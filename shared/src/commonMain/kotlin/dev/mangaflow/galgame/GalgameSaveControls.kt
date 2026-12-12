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
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.rememberFolderPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalSaveControls(game: GalGame, library: GalGameLibrary, enabled: Boolean) {
    if (!galSaveBackupsAvailable) return
    val scope = rememberCoroutineScope()
    val running = game.id in library.activeSessions
    val automaticBackupRunning = running && library.activeSaveGame == game.id
    val allowed = enabled && !running && library.activeSaveGame == null
    var open by remember(game.id) { mutableStateOf(false) }
    var pending by remember(game.id) { mutableStateOf<GalSaveBackup?>(null) }
    var exportId by remember(game.id) { mutableStateOf<String?>(null) }
    var feedback by remember(game.id) { mutableStateOf("") }
    var failed by remember(game.id) { mutableStateOf(false) }
    var backups by remember(game.id) { mutableStateOf<List<GalSaveBackup>>(emptyList()) }
    suspend fun refresh() { backups = library.saveBackups(game.id) }

    fun perform(success: String, action: suspend () -> Unit) {
        if (!allowed) return
        scope.launch {
            failed = false
            feedback = ""
            try {
                action()
                refresh()
                feedback = success
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failed = true
                feedback = failure.message?.take(175) ?: "处理存档失败。"
            }
        }
    }

    LaunchedEffect(game.id, open, running, automaticBackupRunning) {
        if (open && !automaticBackupRunning) try {
            refresh()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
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
    val minutes = game.playtimeMillis / 60_000L
    if (minutes > 0) Text("游玩时长 ${minutes / 60} 小时 ${minutes % 60} 分钟", style = MaterialTheme.typography.bodySmall)
    if (automaticBackupRunning) Text("正在自动备份存档", style = MaterialTheme.typography.bodySmall)
    else if (running) Text("游戏运行中", style = MaterialTheme.typography.bodySmall)
    MotionTextButton(onClick = { open = !open }) { Text(if (open) "收起存档管理" else "管理存档") }
    if (!open) return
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
        val date = localDateAt(backup.createdAt)
        val source = backup.sourceTitle?.let { " · $it" }.orEmpty()
        Text("$date · ${backup.fileCount} 个文件" + if (backup.preRestore) " · 恢复前" else source,
            style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = { pending = backup }, enabled = allowed && selectedFolder != null) { Text("恢复") }
            MotionTextButton(onClick = {
                exportId = backup.id
                val safeTitle = game.title.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(60)
                export.launch("${safeTitle.ifBlank { "galgame" }}-$date.zip")
            }, enabled = allowed) { Text("导出 ZIP") }
        }
        if (pending?.id == backup.id) {
            Text("关闭游戏和运行器后再恢复。将用这份备份恢复上方存档目录，现有存档会先另存为备份。")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionButton(onClick = {
                    pending = null
                    perform("已恢复所选备份。") { library.restoreSaveBackup(game.id, backup.id) }
                }, enabled = allowed) { Text("确认恢复") }
                MotionTextButton(onClick = { pending = null }) { Text("取消") }
            }
        }
    }
}
