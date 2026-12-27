package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal class GalRunningSession(
    val elapsedMillis: () -> Long,
    val completion: Deferred<Long>,
    val display: (@Composable (title: String, onRelease: () -> Unit) -> Unit)? = null,
) {
    val openedAt = wallTimeMillis()
    var finishing by mutableStateOf(false)
    // Accessed under the library's accounting mutex. A sample first moves into the
    // retryable batch, then the batch is removed only after a successful library commit.
    var sampledMillis = -1L
}

internal class GalWindowLink(
    val session: GalRunningSession, val title: String, val enabled: Boolean, val resume: () -> Unit,
)

/** A local minute clock. It observes the process without scheduling any storage writes. */
@Composable
internal fun rememberGalElapsed(elapsed: () -> Long): String {
    var duration by remember(elapsed) { mutableStateOf(elapsed().coerceAtLeast(0L)) }
    LaunchedEffect(elapsed) {
        while (isActive) {
            delay(60_000L - duration % 60_000L)
            duration = elapsed().coerceAtLeast(0L)
        }
    }
    return galTrackedTime(duration.coerceAtLeast(1L))
}

internal data class GalSaveBackup(
    val id: String,
    val createdAt: Long,
    val fileCount: Int,
    val preRestore: Boolean,
    val sourceTitle: String? = null,
    val payloadBytes: Long? = null,
    val addedAt: Long = createdAt,
    // Local receipt only. Never carry this into ZIP exports or accept it from their manifests.
    val cloudVersionKey: String? = null,
)

internal data class GalSaveInventory(val backups: List<GalSaveBackup>, val unreadable: Int)

internal expect val galSaveBackupsAvailable: Boolean

internal class GalBackupExportLauncher(private val request: (String) -> Unit) {
    fun launch(suggestedName: String = "") = request(suggestedName)
}

@Composable
internal expect fun rememberGalBackupExportPicker(onResult: (String?) -> Unit): GalBackupExportLauncher

@Composable
internal expect fun rememberGalBackupImportPicker(onResult: (String?) -> Unit): GalBackupExportLauncher

internal expect suspend fun prepareGalSaveFolder(context: PlatformContext, game: GalGame, uri: String): String
internal expect suspend fun readGalSaveBackups(context: PlatformContext, gameId: String): GalSaveInventory
internal expect suspend fun createGalSaveBackup(context: PlatformContext, game: GalGame): GalSaveBackup
internal expect suspend fun restoreGalSaveBackup(context: PlatformContext, game: GalGame, confirmed: GalSaveBackup): GalSaveBackup
internal expect suspend fun exportGalSaveBackup(context: PlatformContext, game: GalGame, backupId: String, uri: String)
internal expect suspend fun importGalSaveBackup(context: PlatformContext, game: GalGame, uri: String): GalSaveBackup
