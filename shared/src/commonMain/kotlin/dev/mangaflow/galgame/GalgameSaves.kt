package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Deferred

internal class GalRunningSession(
    val elapsedMillis: () -> Long,
    val completion: Deferred<Long>,
    val display: (@Composable (title: String, onRelease: () -> Unit) -> Unit)? = null,
) {
    var recordedMillis = 0L
}

internal data class GalSaveBackup(
    val id: String,
    val createdAt: Long,
    val fileCount: Int,
    val preRestore: Boolean,
    val sourceTitle: String? = null,
)

internal expect val galSaveBackupsAvailable: Boolean

internal class GalBackupExportLauncher(private val request: (String) -> Unit) {
    fun launch(suggestedName: String = "") = request(suggestedName)
}

@Composable
internal expect fun rememberGalBackupExportPicker(onResult: (String?) -> Unit): GalBackupExportLauncher

@Composable
internal expect fun rememberGalBackupImportPicker(onResult: (String?) -> Unit): GalBackupExportLauncher

internal expect suspend fun prepareGalSaveFolder(context: PlatformContext, game: GalGame, uri: String): String
internal expect suspend fun readGalSaveBackups(context: PlatformContext, gameId: String): List<GalSaveBackup>
internal expect suspend fun createGalSaveBackup(context: PlatformContext, game: GalGame): GalSaveBackup
internal expect suspend fun restoreGalSaveBackup(context: PlatformContext, game: GalGame, backupId: String): GalSaveBackup?
internal expect suspend fun exportGalSaveBackup(context: PlatformContext, game: GalGame, backupId: String, uri: String)
internal expect suspend fun importGalSaveBackup(context: PlatformContext, game: GalGame, uri: String): GalSaveBackup
