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

internal expect suspend fun inspectGalBatch(context: PlatformContext, rootUri: String): List<GalFolder>
