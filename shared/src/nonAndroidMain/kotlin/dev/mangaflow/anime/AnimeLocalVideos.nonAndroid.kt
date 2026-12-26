package dev.mangaflow.anime

import dev.mangaflow.anime.player.AnimeDocumentVideo
import dev.mangaflow.anime.player.AnimeLocalMediaLease
import dev.mangaflow.anime.player.AnimeLocalResource
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.storage.LocalDocument
import dev.mangaflow.storage.localDocumentFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okio.FileHandle
import okio.FileSystem
import okio.SYSTEM
import okio.use

private fun selectedPath(uri: String): okio.Path {
    val selected = localDocumentFile(uri)
    // The desktop chooser emits file:/D:/... while native Okio drive paths use backslashes.
    val path = if (windowsPlatform) StorageFile(selected.path.replace('/', '\\')).nativePath else selected.nativePath
    require(path.isAbsolute)
    val canonical = FileSystem.SYSTEM.canonicalize(path)
    require(canonical == path)
    return canonical
}

internal actual suspend fun localAnimeFolder(context: PlatformContext, uri: String): List<LocalDocument> {
    val system = FileSystem.SYSTEM
    val root = selectedPath(uri)
    require(system.metadata(root).isDirectory)
    val documents = mutableListOf<LocalDocument>()
    var visited = 0
    for (path in system.listRecursively(root, followSymlinks = false)) {
        currentCoroutineContext().ensureActive()
        require(++visited <= 20_000 && path.segments.size - root.segments.size <= 12)
        if (!isLocalVideoName(path.name)) continue
        val metadata = system.metadata(path)
        if (!metadata.isRegularFile || metadata.symlinkTarget != null || system.canonicalize(path) != path) continue
        documents += LocalDocument(StorageFile(path).toURI(), path.relativeTo(root).toString().replace('\\', '/'))
        require(documents.size <= LOCAL_VIDEO_LIMIT)
    }
    return documents
}

internal actual fun localAnimeFile(context: PlatformContext, document: LocalDocument): LocalAnimeFile {
    val system = FileSystem.SYSTEM
    val path = selectedPath(document.uri)
    val file = StorageFile(path)
    val size = file.length()
    val modified = file.lastModified()
    fun stamp(handle: FileHandle): Pair<String, String> {
        val metadata = system.metadata(path)
        require(metadata.isRegularFile && metadata.symlinkTarget == null && system.canonicalize(path) == path &&
            metadata.size == size && file.lastModified() == modified)
        require(handle.size() == size)
        return localVideoStamp(file.path, size, modified) { position, length ->
            val buffer = ByteArray(length)
            var count = 0
            while (count < length) {
                val read = handle.read(position + count, buffer, count, length - count)
                check(read > 0)
                count += read
            }
            buffer
        }
    }
    require(file.isFile && size > 0)
    val (key, mime) = system.openReadOnly(path).use { stamp(it) }
    val name = when (mime) {
        "video/x-matroska" -> "video.mkv"
        "video/mp2t" -> "video.ts"
        else -> "video.mp4"
    }
    return LocalAnimeFile(key, document.name, size, mime) {
        require(system.canonicalize(path) == path && file.isFile && file.length() == size && file.lastModified() == modified)
        val handle = system.openReadOnly(path)
        try {
            check(stamp(handle).first == key) { "视频已变化，请重新选择。" }
            val entry = AnimeLocalResource(file, mime, size)
            val reader = object : AnimeDocumentVideo {
                override val size: Long = entry.size
                override val mime: String = entry.mimeType
                override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int) =
                    handle.read(position, buffer, offset, length)
                override fun close() = handle.close()
            }
            AnimeLocalMediaLease(name, mapOf(name to entry), document = reader) {
                runCatching { reader.close() }
            }
        } catch (failure: Throwable) {
            runCatching { handle.close() }
            throw failure
        }
    }
}
