package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import dev.mangaflow.platform.PlatformContext

@Composable
internal actual fun GalRuntimeManagement(
    context: PlatformContext,
    game: GalGame?,
    runner: GalRunner?,
    library: GalGameLibrary,
    onNotice: (String) -> Unit,
    onPlayReady: ((prepareEngineCore: Boolean) -> Unit)?,
) = Unit

@Composable
internal actual fun ObserveGalController(active: Boolean, onAction: (GalControllerAction) -> Unit) = Unit

internal actual suspend fun inspectGalBatch(
    context: PlatformContext, rootUri: String, registered: Set<String>,
    onProgress: suspend (GalScanProgress) -> Unit,
): GalBatchScan = GalBatchScan()

internal actual suspend fun validGalWindowsEntry(folderUri: String, executable: String): Boolean = false
