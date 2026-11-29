package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import dev.mangaflow.storage.WallpaperStore

internal actual val localWallpaperEngineAvailable: Boolean = false

@Composable
internal actual fun LocalWallpaperEngineSheet(
    visible: Boolean,
    store: WallpaperStore,
    onDismiss: () -> Unit,
    onApplied: () -> Unit,
) = Unit
