package dev.mangaflow.novel

import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.filesDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import okio.SYSTEM

/** Flat, private folders only. Never follow a link into a user's original documents. */
internal fun StorageFile.novelDirectoryExists(): Boolean {
    val info = FileSystem.SYSTEM.metadataOrNull(nativePath) ?: return false
    check(info.isDirectory && info.symlinkTarget == null) { "小说存储目录异常。" }
    return true
}

internal fun StorageFile.novelChildren(): List<Path> =
    if (novelDirectoryExists()) FileSystem.SYSTEM.list(nativePath) else emptyList()

// An archive can be retired after its writer has released the index lock.
// Check both directories again, including during cold-start orphan cleanup.
internal fun StorageFile.retireNovelGeneration(): Boolean = try {
    val root = checkNotNull(parentFile)
    !root.novelDirectoryExists() || !novelDirectoryExists() || deleteRecursively()
} catch (_: Exception) {
    false
}

internal suspend fun StorageFile.novelDirectoryBytes(): Long {
    var total = 0L
    for (file in novelChildren()) {
        currentCoroutineContext().ensureActive()
        val info = FileSystem.SYSTEM.metadata(file)
        if (info.isRegularFile && info.symlinkTarget == null) {
            total += checkNotNull(info.size) { "小说文件大小暂不可用。" }
        }
    }
    return total
}

// One immutable generation per archive. Queue progress and a new chapter
// publication need not restat thousands of already measured image files.
internal suspend fun novelChapterBytes(
    context: PlatformContext,
    entries: List<NovelDownload>,
    known: Map<String, Long> = emptyMap(),
): Map<String, Long> = withContext(Dispatchers.IO) {
    val root = StorageFile(applicationContext(context).filesDir, "novel-offline")
    root.novelDirectoryExists()
    entries.associate { entry ->
        currentCoroutineContext().ensureActive()
        val id = entry.generation
        id to (known[id] ?: StorageFile(root, id).novelDirectoryBytes())
    }
}

/** Same published copies as the Downloads page. No staging files, library metadata or external originals. */
internal suspend fun novelOfflineBytes(context: PlatformContext): Long = withContext(Dispatchers.IO) {
    val store = NovelLibraryStore.get(context)
    store.awaitRestoreReady()
    val snapshot = store.state.value
    val chapters = novelChapterBytes(context, snapshot.downloads + snapshot.damaged)
    val imports = LocalNovelSource(context).copies(includeBooks = false)
    chapters.values.sum() + imports.sumOf { it.bytes }
}

internal class NovelOfflineRemoval(
    val entries: List<NovelDownload>,
    val bytes: Long?,
    damaged: Set<NovelDownload>,
    val filtered: Boolean = false,
) {
    val damagedEntries = entries.filterTo(mutableSetOf()) { it in damaged }
    val first get() = entries.first()
    val scope get() = if (entries.size == 1) first.chapter.title
        else entries.firstNotNullOfOrNull { it.order?.volumeTitle?.takeIf(String::isNotBlank) }
            ?: "${first.chapter.title} … ${entries.last().chapter.title}"
}
