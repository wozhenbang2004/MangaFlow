package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

internal actual suspend fun prepareGalDownloadedArchive(
    context: PlatformContext,
    file: GalDownloadedFile,
    password: String?,
    onProgress: (Long) -> Unit,
): GalPreparedPackage {
    var installedRoot: String? = null
    try {
        return withContext(Dispatchers.IO) {
            val archive = readableGalPackage(context, file) ?: error("下载文件已移动或不可读取。")
            val destination = galWindowsInstalls(context)
            val folder = unpackGalPackage(archive, file.fileName.substringAfterLast('.').lowercase(), password,
                destination, onProgress)
            installedRoot = destination.resolve(destination.relativize(folder).getName(0)).toUri().toString()
            describeGalExtraction(destination, folder, file.fileName)
        }
    } catch (failure: Exception) {
        installedRoot?.let { root -> withContext(NonCancellable) { discardGalPreparedArchive(context, root) } }
        throw failure
    }
}

internal actual suspend fun discardGalPreparedArchive(context: PlatformContext, installedRoot: String) {
    withContext(Dispatchers.IO) {
        runCatching { galPreparedRoot(galWindowsInstalls(context), installedRoot)?.let(::deleteGalPreparedTree) }
    }
}

private fun galWindowsInstalls(context: PlatformContext): Path =
    Files.createDirectories(Path.of(context.dataRoot)).toRealPath().resolve("galgame-library")
