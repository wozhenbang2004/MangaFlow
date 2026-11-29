package dev.mangaflow.galgame

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal actual fun rememberGalBackupExportPicker(onResult: (String?) -> Unit): GalBackupExportLauncher {
    val latest = rememberUpdatedState(onResult)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        latest.value(it?.toString())
    }
    return remember(picker) { GalBackupExportLauncher { picker.launch(it) } }
}

@Composable
internal actual fun rememberGalBackupImportPicker(onResult: (String?) -> Unit): GalBackupExportLauncher {
    val latest = rememberUpdatedState(onResult)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        latest.value(it?.toString())
    }
    return remember(picker) {
        GalBackupExportLauncher {
            picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        }
    }
}

internal actual suspend fun exportGalSaveBackup(context: PlatformContext, game: GalGame, backupId: String, uri: String) {
    withContext(Dispatchers.IO) {
        val target = androidGalSaveTransferUri(uri)
        val staged = File.createTempFile("kayo-save-", ".zip", context.cacheDir)
        try {
            staged.outputStream().use { output ->
                writeGalSaveArchive(output, androidGalSnapshots(context, game.id), backupId, game.title)
            }
            currentCoroutineContext().ensureActive()
            checkNotNull(context.contentResolver.openOutputStream(target, "wt")) { "无法写入所选文件。" }.use { output ->
                staged.inputStream().use { input ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        output.write(buffer, 0, count)
                    }
                }
            }
        } finally {
            staged.delete()
        }
    }
}

internal actual suspend fun importGalSaveBackup(context: PlatformContext, game: GalGame, uri: String): GalSaveBackup =
    withContext(Dispatchers.IO) {
        val source = androidGalSaveTransferUri(uri)
        checkNotNull(context.contentResolver.openInputStream(source)) { "无法读取所选存档备份。" }.use { input ->
            readGalSaveArchive(input, androidGalSnapshots(context, game.id))
        }
    }

private fun androidGalSaveTransferUri(value: String): Uri =
    Uri.parse(value).also { check(it.scheme == "content" && !it.authority.isNullOrBlank()) { "无法访问所选备份文件。" } }
