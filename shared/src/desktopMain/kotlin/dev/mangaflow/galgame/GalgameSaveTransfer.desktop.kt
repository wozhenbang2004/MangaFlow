package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

@Composable
internal actual fun rememberGalBackupExportPicker(onResult: (String?) -> Unit): GalBackupExportLauncher =
    desktopGalBackupPicker(saving = true, onResult = onResult)

@Composable
internal actual fun rememberGalBackupImportPicker(onResult: (String?) -> Unit): GalBackupExportLauncher =
    desktopGalBackupPicker(saving = false, onResult = onResult)

@Composable
private fun desktopGalBackupPicker(saving: Boolean, onResult: (String?) -> Unit): GalBackupExportLauncher {
    val latest = rememberUpdatedState(onResult)
    val scope = rememberCoroutineScope()
    return remember(saving) {
        GalBackupExportLauncher { name ->
            SwingUtilities.invokeLater {
                val result = runCatching {
                    val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
                        ?: Window.getWindows().lastOrNull { it.isShowing && it.owner == null }
                    val chooser = JFileChooser().apply {
                        dialogTitle = if (saving) "导出 Galgame 存档" else "导入 Galgame 存档"
                        fileFilter = FileNameExtensionFilter("Galgame 存档 ZIP", "zip")
                        fileSelectionMode = JFileChooser.FILES_ONLY
                        if (saving) selectedFile = File(currentDirectory, File(name).name)
                    }
                    val choice = if (saving) chooser.showSaveDialog(owner) else chooser.showOpenDialog(owner)
                    if (choice != JFileChooser.APPROVE_OPTION) null else {
                        val file = chooser.selectedFile
                        if (saving && !file.name.endsWith(".zip", ignoreCase = true)) {
                            File(file.parentFile, "${file.name}.zip").toURI().toString()
                        } else file.toURI().toString()
                    }
                }
                if (result.isFailure) PlatformNotices.show("无法打开存档文件选择器。")
                scope.launch { latest.value(result.getOrNull()) }
            }
        }
    }
}

internal actual suspend fun exportGalSaveBackup(context: PlatformContext, game: GalGame, backupId: String, uri: String) {
    withContext(Dispatchers.IO) {
        val path = desktopGalSaveTransferPath(uri)
        check(!Files.exists(path, NOFOLLOW_LINKS)) { "该名称已存在，请换一个文件名后重试。" }
        val temporary = Files.createTempFile(path.parent, ".kayo-save-", ".tmp")
        try {
            Files.newOutputStream(temporary).use { output ->
                writeGalSaveArchive(output, desktopGalSnapshots(context, game.id), backupId, game.title)
            }
            currentCoroutineContext().ensureActive()
            Files.move(temporary, path)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}

internal actual suspend fun importGalSaveBackup(context: PlatformContext, game: GalGame, uri: String): GalSaveBackup =
    withContext(Dispatchers.IO) {
        val path = desktopGalSaveTransferPath(uri)
        check(Files.isRegularFile(path)) { "无法读取所选存档备份。" }
        Files.newInputStream(path).use { input -> readGalSaveArchive(input, desktopGalSnapshots(context, game.id)) }
    }

private fun desktopGalSaveTransferPath(uri: String): Path =
    runCatching { Path.of(URI(uri)).toAbsolutePath().normalize() }.getOrElse {
        throw IllegalArgumentException("无法访问所选备份文件。", it)
    }
