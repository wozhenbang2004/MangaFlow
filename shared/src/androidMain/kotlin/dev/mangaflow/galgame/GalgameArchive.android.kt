package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths

internal actual suspend fun prepareGalDownloadedArchive(
    context: PlatformContext,
    file: GalDownloadedFile,
    password: String?,
    onProgress: (Long) -> Unit,
): GalPreparedPackage {
    var installedRoot: String? = null
    try {
        return withContext(Dispatchers.IO) {
            val uri = storedGameUri(context, file) ?: error("下载文件已移动或不可读取。")
            val destination = galAndroidInstalls(context)
            suspend fun unpack(input: Path): GalPreparedPackage {
                val folder = unpackGalPackage(input, file.fileName.substringAfterLast('.').lowercase(), password,
                    destination, onProgress)
                installedRoot = destination.resolve(destination.relativize(folder).getName(0)).toUri().toString()
                return describeGalExtraction(destination, folder, file.fileName)
            }
            val direct = context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                // Duplicate a real seekable file while the provider keeps the original descriptor open.
                val procPath = Paths.get("/proc/self/fd", descriptor.fd.toString())
                if (descriptor.statSize > 0 && Files.isRegularFile(procPath) && Files.isReadable(procPath)) unpack(procPath)
                else null
            }
            if (direct != null) return@withContext direct
            val staging = Files.createTempFile(context.cacheDir.toPath(), ".galgame-", ".archive")
            try {
                val job = currentCoroutineContext()
                context.contentResolver.openInputStream(uri)?.use { input ->
                    Files.newOutputStream(staging).buffered(128 * 1024).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            job.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                } ?: error("无法读取下载文件。")
                unpack(staging)
            } finally {
                Files.deleteIfExists(staging)
            }
        }
    } catch (failure: Exception) {
        installedRoot?.let { root -> withContext(NonCancellable) { discardGalPreparedArchive(context, root) } }
        throw failure
    }
}

internal actual suspend fun discardGalPreparedArchive(context: PlatformContext, installedRoot: String) {
    withContext(Dispatchers.IO) {
        runCatching { galPreparedRoot(galAndroidInstalls(context), installedRoot)?.let(::deleteGalPreparedTree) }
    }
}

internal fun managedGalgameFolder(context: PlatformContext, uri: String): Path? = runCatching {
    val root = galAndroidInstalls(context).toRealPath()
    val folder = Paths.get(URI(uri)).toRealPath()
    if (folder == root || !folder.startsWith(root) || !Files.isDirectory(folder, NOFOLLOW_LINKS)) return null
    val install = root.resolve(root.relativize(folder).getName(0))
    folder.takeIf { galPreparedRoot(root, install.toUri().toString()) != null }
}.getOrNull()

@Suppress("DEPRECATION")
private fun galAndroidInstalls(context: PlatformContext): Path {
    // Android/media is visible to a separately installed runner that has its own storage grant.
    val shared = context.externalMediaDirs.firstOrNull { it != null }
        ?: error("设备没有可供游戏运行器使用的共享存储。")
    return Files.createDirectories(shared.toPath()).toRealPath().resolve("Kayo").resolve("Galgame")
}
