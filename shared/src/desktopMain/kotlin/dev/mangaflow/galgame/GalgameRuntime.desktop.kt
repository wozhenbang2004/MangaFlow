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
