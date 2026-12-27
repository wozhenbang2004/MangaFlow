package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path

internal actual suspend fun prepareGalDownloadedArchive(
    context: PlatformContext,
    file: GalDownloadedFile,
    password: String?,
    destinationUri: String?,
    onVerified: suspend () -> Unit,
    onProgress: (Long) -> Unit,
): GalPreparedPackage {
    var installedRoot: String? = null
    try {
        return withContext(Dispatchers.IO) {
            val archive = readableGalPackage(context, file) ?: throw GalPackageUnavailable()
            val destination = galWindowsInstalls(context, destinationUri)
            file.verifyArchive(archive)
            onVerified()
            val folder = unpackGalPackage(archive, file.fileName.substringAfterLast('.').lowercase(), password,
                destination, onProgress)
            installedRoot = destination.resolve(destination.relativize(folder).getName(0)).toUri().toString()
            describeGalExtraction(destination, folder, file.fileName)
        }
    } catch (failure: Exception) {
        installedRoot?.let { root -> withContext(NonCancellable) { discardGalPreparedArchive(context, root, destinationUri) } }
        throw failure
    }
}

internal actual suspend fun discardGalPreparedArchive(context: PlatformContext, installedRoot: String, destinationUri: String?) {
    withContext(Dispatchers.IO) {
        runCatching { galPreparedRoot(galWindowsInstalls(context, destinationUri), installedRoot)?.let(::deleteGalPreparedTree) }
    }
}

private fun galWindowsInstalls(context: PlatformContext, destinationUri: String?): Path {
    val parent = if (destinationUri == null) Files.createDirectories(Path.of(context.dataRoot))
        else Path.of(URI(destinationUri)).also { check(Files.isDirectory(it)) { "请选择可用的游戏安装文件夹。" } }
    return parent.toRealPath().resolve("galgame-library")
}
