package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import dev.mangaflow.platform.PlatformContext

@Composable
internal actual fun GalRuntimeManagement(
    context: PlatformContext,
    game: GalGame?,
    runner: GalRunner?,
    downloads: GalDownloadCenter,
    onNotice: (String) -> Unit,
    onPlayReady: (() -> Unit)?,
) = Unit

@Composable
internal actual fun ObserveGalController(active: Boolean, onAction: (GalControllerAction) -> Unit) = Unit

internal actual suspend fun inspectGalBatch(context: PlatformContext, rootUri: String): List<GalFolder> = emptyList()
