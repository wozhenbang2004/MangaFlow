package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.mangaflow.platform.PlatformContext

@Composable
internal expect fun GalRuntimeManagement(
    context: PlatformContext,
    game: GalGame?,
    runner: GalRunner?,
    downloads: GalDownloadCenter,
    onNotice: (String) -> Unit,
    onPlayReady: (() -> Unit)? = null,
)

internal enum class GalControllerAction { LEFT, RIGHT, UP, DOWN, CONFIRM, BACK }

internal val LocalWorkspaceControllerKeys = staticCompositionLocalOf<((GalControllerAction) -> Unit)?> { null }

@Composable
internal expect fun ObserveGalController(active: Boolean, onAction: (GalControllerAction) -> Unit)

internal data class GalScanProgress(val name: String, val index: Int = 0, val total: Int = 0)

internal data class GalBatchScan(
    val root: String = "",
    val folders: List<GalFolder> = emptyList(),
    val known: Int = 0,
    val unreadable: Int = 0,
    val unsupported: Int = 0,
    val limited: Boolean = false,
)

internal expect suspend fun inspectGalBatch(
    context: PlatformContext, rootUri: String, registered: Set<String>,
    onProgress: suspend (GalScanProgress) -> Unit,
): GalBatchScan

internal expect suspend fun validGalWindowsEntry(folderUri: String, executable: String): Boolean
