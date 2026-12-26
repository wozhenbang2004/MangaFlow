package dev.mangaflow.storage

import dev.mangaflow.platform.storage.StorageFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import okio.SYSTEM

/** Account for originals and transfer parts, without following links or hiding directory read errors. */
internal suspend fun measureOfflineBytes(root: StorageFile): Long = withContext(Dispatchers.IO) {
    val fs = FileSystem.SYSTEM
    val rootInfo = fs.metadata(root.nativePath)
    check(rootInfo.isDirectory && rootInfo.symlinkTarget == null) { "离线目录不可用" }
    val folders = ArrayDeque<Path>()
    folders.addLast(root.nativePath)
    val context = currentCoroutineContext()
    var bytes = 0L
    while (folders.isNotEmpty()) {
        context.ensureActive()
        for (child in fs.list(folders.removeLast())) {
            context.ensureActive()
            // A concurrently completed transfer can rename a part between list and stat.
            val info = fs.metadataOrNull(child) ?: continue
            if (info.symlinkTarget != null) continue
            if (info.isDirectory) folders.addLast(child)
            else if (info.isRegularFile) {
                val size = checkNotNull(info.size)
                check(size in 0L..(Long.MAX_VALUE - bytes))
                bytes += size
            }
        }
    }
    bytes
}
