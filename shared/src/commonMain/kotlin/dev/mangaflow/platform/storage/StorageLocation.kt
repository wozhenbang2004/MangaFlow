package dev.mangaflow.platform.storage

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.StateFlow

data class StorageLocationStatus(val currentPath: String, val pendingPath: String?, val issue: String?)

interface StorageLocationController {
    val status: StateFlow<StorageLocationStatus>
    suspend fun schedule(parentFolderUri: String)
    suspend fun cancel()
}

val LocalDesktopStorageLocation = staticCompositionLocalOf<StorageLocationController?> { null }
