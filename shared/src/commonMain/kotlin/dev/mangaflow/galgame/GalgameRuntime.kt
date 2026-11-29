package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import dev.mangaflow.platform.PlatformContext

@Composable
internal expect fun GalRuntimeManagement(
    context: PlatformContext,
    game: GalGame?,
    runner: GalRunner?,
    downloads: GalDownloadCenter,
    onNotice: (String) -> Unit,
)

internal enum class GalControllerAction { LEFT, RIGHT, UP, DOWN, CONFIRM, BACK }

@Composable
internal expect fun ObserveGalController(active: Boolean, onAction: (GalControllerAction) -> Unit)

internal expect suspend fun inspectGalBatch(context: PlatformContext, rootUri: String): List<GalFolder>
