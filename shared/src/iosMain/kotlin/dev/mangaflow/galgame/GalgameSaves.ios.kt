package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.mangaflow.platform.PlatformContext

internal actual val galSaveBackupsAvailable: Boolean = false

internal actual suspend fun galSaveRecoveryWarning(context: PlatformContext, game: GalGame): String? = null

@Composable
internal actual fun rememberGalBackupExportPicker(onResult: (String?) -> Unit): GalBackupExportLauncher =
    remember(onResult) { GalBackupExportLauncher { onResult(null) } }

@Composable
internal actual fun rememberGalBackupImportPicker(onResult: (String?) -> Unit): GalBackupExportLauncher =
    remember(onResult) { GalBackupExportLauncher { onResult(null) } }

internal actual suspend fun prepareGalSaveFolder(context: PlatformContext, game: GalGame, uri: String): String =
    error("此平台暂不支持 Galgame 存档备份。")

internal actual suspend fun galManagedFiles(context: PlatformContext, visibleGameIds: List<String>): GalManagedFiles? = null

internal actual suspend fun readGalSaveBackups(context: PlatformContext, gameId: String): GalSaveInventory =
    GalSaveInventory(emptyList(), unreadable = 0)

internal actual suspend fun readGalSaveContents(context: PlatformContext, game: GalGame): GalSaveContents =
    error("此平台暂不支持 Galgame 存档备份。")

internal actual suspend fun createGalSaveBackup(
    context: PlatformContext, game: GalGame, processExitCode: Int?, reviewed: GalSaveContents?,
): GalSaveBackup =
    error("此平台暂不支持 Galgame 存档备份。")

internal actual suspend fun compareGalSaveBackup(context: PlatformContext, game: GalGame, confirmed: GalSaveBackup): GalRestoreReview =
    error("此平台暂不支持 Galgame 存档恢复。")

internal actual suspend fun restoreGalSaveBackup(
    context: PlatformContext, game: GalGame, confirmed: GalSaveBackup, review: GalRestoreReview,
): GalSaveBackup =
    error("此平台暂不支持 Galgame 存档恢复。")

internal actual suspend fun exportGalSaveBackup(context: PlatformContext, game: GalGame, backupId: String, uri: String) {
    error("此平台暂不支持 Galgame 存档导出。")
}

internal actual suspend fun importGalSaveBackup(context: PlatformContext, game: GalGame, uri: String): GalSaveBackup =
    error("此平台暂不支持 Galgame 存档导入。")
