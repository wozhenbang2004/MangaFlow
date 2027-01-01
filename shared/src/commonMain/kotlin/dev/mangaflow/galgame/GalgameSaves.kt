package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.wallTimeMillis
import io.ktor.http.decodeURLPart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.datetime.TimeZone

internal class GalRunningSession(
    val elapsedMillis: () -> Long,
    val completion: Deferred<Long>,
    val exitCode: () -> Int? = { null },
    val exit: GalSessionExit? = null,
    val display: (@Composable (title: String, onRelease: () -> Unit) -> Unit)? = null,
) {
    val openedAt = wallTimeMillis()
    // A new process for the same library entry must acquire its own presentation.
    val windowToken = Any()
    var finishing by mutableStateOf(false)
    // Accessed under the library's accounting mutex. A sample first moves into the
    // retryable batch, then the batch is removed only after a successful library commit.
    var sampledMillis = -1L
    var segmentZone = TimeZone.currentSystemDefault()
}

internal class GalWindowLink(
    val session: GalRunningSession, val title: String, val enabled: Boolean,
    val closing: Boolean = false, val close: (() -> Unit)? = null, val resume: () -> Unit,
)

/** A local minute clock. It observes the process without scheduling any storage writes. */
@Composable
internal fun rememberGalElapsed(elapsed: () -> Long): String = rememberGalElapsed(elapsed, active = true)

@Composable
internal fun rememberGalElapsed(elapsed: () -> Long, active: Boolean): String {
    var duration by remember(elapsed) { mutableStateOf(elapsed().coerceAtLeast(0L)) }
    if (active && galInForeground()) LaunchedEffect(elapsed) {
        duration = elapsed().coerceAtLeast(0L)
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
    val payloadSha256: String? = null,
    val edition: GalSaveEdition? = null,
    // Like the cloud receipt, this binding stays in the local version record only.
    val localBinding: String? = null,
    // Only a confirmed Windows process exit has a code. Never derive one from a timeout.
    val processExitCode: Int? = null,
)

/** A portable hint for comparing saves, never a launch instruction or proof of compatibility.
 * Exclude executable paths, account data, package signatures and local game ids. */
internal data class GalSaveEdition(
    val engine: GalEngine, val runner: GalRunner, val androidVersion: Long?,
) {
    val label: String get() = listOfNotNull(
        engine.takeUnless { it == GalEngine.UNKNOWN }?.title,
        runner.takeUnless { it == GalRunner.AUTO }?.title,
        androidVersion?.let { "版本号 $it" },
    ).joinToString(" · ").ifBlank { "未记录版本" }

    fun differsFrom(local: GalSaveEdition): Boolean =
        engine != GalEngine.UNKNOWN && local.engine != GalEngine.UNKNOWN && engine != local.engine ||
            runner != GalRunner.AUTO && local.runner != GalRunner.AUTO && runner != local.runner ||
            androidVersion != null && local.androidVersion != null && androidVersion != local.androidVersion
}

internal fun GalGame.saveEdition() = GalSaveEdition(engine, resolveGalRunner(this), androidVersionCode?.takeIf { it > 0 })

/** The library id survives relocation and changing an EXE. Detect those edits even when two
 * editions share a title and engine. Never put this device-specific value into an archive. */
internal fun GalGame.saveBinding(): String = sha256(listOf(
    id, addedAt.toString(), folderUri, executable, androidPackageName, androidSigningKey,
    androidVersionCode?.toString(), pspDocumentUri, saveFolderUri,
).joinToString("") { value -> if (value == null) "-1:" else "${value.length}:$value" }.encodeToByteArray()).galCloudHex()

/** Comparison only. Two editions can point to the same tree, or one can contain the other. */
internal fun GalGame.sharesSaveTree(other: GalGame): Boolean {
    fun key(value: String): String {
        if (!value.startsWith("content://")) return value.galFolderKey()
        return runCatching { value.substringBefore("/document/").decodeURLPart() }.getOrDefault(value)
            .trimEnd('/').lowercase()
    }
    val root = saveFolderUri ?: return false
    val peer = other.saveFolderUri ?: return false
    val a = key(root)
    val b = key(peer)
    return a == b || a.startsWith("$b/") || b.startsWith("$a/")
}

internal data class GalSaveInventory(val backups: List<GalSaveBackup>, val unreadable: Int)

/** Ephemeral proof of the two trees the user compared. No names or file contents are retained. */
internal data class GalSaveContents(
    val files: Int, val bytes: Long, val payload: String, val directories: Int, val layout: String,
)

// In-memory only. A game can start, finish and leave identical files between two
// taps. A preview also belongs to every edition sharing that save tree.
internal data class GalSaveActivity(val generation: Long, val peers: Map<String, Long>)
internal data class GalUploadReview(val current: GalSaveContents, val activity: GalSaveActivity)

internal data class GalRestoreReview(
    val current: GalSaveContents, val selected: GalSaveContents,
    val added: Int, val updated: Int, val removed: Int,
    val activity: GalSaveActivity? = null,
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
internal expect suspend fun galSaveRecoveryWarning(context: PlatformContext, game: GalGame): String?
internal expect suspend fun readGalSaveBackups(context: PlatformContext, gameId: String): GalSaveInventory
internal expect suspend fun readGalSaveContents(context: PlatformContext, game: GalGame): GalSaveContents
internal expect suspend fun createGalSaveBackup(
    context: PlatformContext, game: GalGame, processExitCode: Int? = null, reviewed: GalSaveContents? = null,
): GalSaveBackup
internal expect suspend fun compareGalSaveBackup(context: PlatformContext, game: GalGame, confirmed: GalSaveBackup): GalRestoreReview
internal expect suspend fun restoreGalSaveBackup(
    context: PlatformContext, game: GalGame, confirmed: GalSaveBackup, review: GalRestoreReview,
): GalSaveBackup
internal expect suspend fun exportGalSaveBackup(context: PlatformContext, game: GalGame, backupId: String, uri: String)
internal expect suspend fun importGalSaveBackup(context: PlatformContext, game: GalGame, uri: String): GalSaveBackup
