package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import dev.mangaflow.json.JSONArray
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths

internal actual suspend fun prepareGalDownloadedArchive(
    context: PlatformContext,
    file: GalDownloadedFile,
    password: String?,
    destinationUri: String?,
    onVerified: suspend () -> Unit,
    onProgress: (Long) -> Unit,
): GalPreparedPackage {
    require(destinationUri == null) { "此平台由 Kayo 管理游戏安装目录。" }
    var installedRoot: String? = null
    try {
        return withContext(Dispatchers.IO) {
            val uri = storedGameUri(context, file) ?: throw GalPackageUnavailable()
            val destination = galAndroidInstalls(context, create = true)
            suspend fun unpack(input: Path, descriptor: Boolean = false): GalPreparedPackage {
                file.verifyArchive(input, descriptor)
                onVerified()
                val folder = unpackGalPackage(input, file.fileName.substringAfterLast('.').lowercase(), password,
                    destination, onProgress)
                installedRoot = destination.resolve(destination.relativize(folder).getName(0)).toUri().toString()
                val prepared = describeGalExtraction(destination, folder, file.fileName)
                recordGalManagedFolder(context, destination, folder)
                return prepared.copy(folder = inspectAndroidGalEdition(context, prepared.folder))
            }
            val direct = context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                // Duplicate a real seekable file while the provider keeps the original descriptor open.
                val procPath = Paths.get("/proc/self/fd", descriptor.fd.toString())
                if (descriptor.statSize > 0 && Files.isRegularFile(procPath) && Files.isReadable(procPath))
                    unpack(procPath, descriptor = true)
                else null
            }
            if (direct != null) return@withContext direct
            val staging = Files.createTempFile(context.cacheDir.toPath(), ".galgame-", ".archive")
            try {
                val job = currentCoroutineContext()
                context.contentResolver.openInputStream(uri)?.use { input ->
                    Files.newOutputStream(staging).buffered(128 * 1024).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var bytes = 0L
                        while (true) {
                            job.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            bytes += count
                            if (bytes > (file.bytes ?: GAL_PACKAGE_LIMIT)) throw GalPackageChanged()
                            output.write(buffer, 0, count)
                        }
                    }
                } ?: throw GalPackageUnavailable()
                unpack(staging)
            } finally {
                Files.deleteIfExists(staging)
            }
        }
    } catch (failure: Exception) {
        installedRoot?.let { root -> withContext(NonCancellable) { discardGalPreparedArchive(context, root, null) } }
        throw failure
    }
}

internal actual suspend fun discardGalPreparedArchive(context: PlatformContext, installedRoot: String, destinationUri: String?) {
    if (destinationUri != null) return
    withContext(Dispatchers.IO) {
        runCatching {
            val destination = galAndroidInstalls(context)
            require(destination.toRealPath() == destination)
            val install = galPreparedRoot(destination, installedRoot) ?: return@runCatching
            managedInstallReceipts(context).edit().remove(install.fileName.toString()).commit()
            deleteGalPreparedTree(install)
        }
    }
}

private fun managedInstallReceipts(context: PlatformContext) =
    context.getSharedPreferences("kayo_android_galgame_installs_v1", 0)

private fun recordGalManagedFolder(context: PlatformContext, destination: Path, folder: Path) {
    val relative = destination.relativize(folder)
    check(managedInstallReceipts(context).edit()
        .putString(relative.getName(0).toString(), folder.toString()).commit()) {
        "无法记录游戏的本机安装位置。"
    }
}

/** Old releases wrote the exact extracted game directory to the private library. Portable
 * library imports discard folder URIs, and the Android picker only registers content trees. */
private fun recordedLegacyGalFolder(context: PlatformContext, folder: Path): Boolean {
    val raw = context.getSharedPreferences("galgame_library_v1", 0).getString("games", null) ?: return false
    val games = JSONArray(raw)
    for (index in 0 until games.length()) {
        val value = games.optJSONObject(index)?.optString("folder").orEmpty()
        if (value.startsWith("file:") && runCatching { Paths.get(URI(value)) == folder }.getOrDefault(false)) return true
    }
    return false
}

internal fun managedGalgameFolder(context: PlatformContext, uri: String, migrate: Boolean = true): Path? = runCatching {
    val root = galAndroidInstalls(context)
    val folder = Paths.get(URI(uri))
    if (folder == root || !folder.startsWith(root) || folder.normalize() != folder ||
        root.toRealPath() != root || folder.toRealPath() != folder || !Files.isDirectory(folder, NOFOLLOW_LINKS)) return null
    val relative = root.relativize(folder)
    val install = root.resolve(relative.getName(0))
    if (galPreparedRoot(root, install.toUri().toString()) == null) return null
    val receipt = managedInstallReceipts(context).getString(install.fileName.toString(), null)
    if (receipt != null) return folder.takeIf { receipt == folder.toString() }
    if (!migrate || !recordedLegacyGalFolder(context, folder)) return null
    recordGalManagedFolder(context, root, folder)
    folder
}.getOrNull()

@Suppress("DEPRECATION")
internal fun galAndroidMediaRoot(context: PlatformContext, create: Boolean = false): Path {
    val shared = context.externalMediaDirs.firstOrNull { it != null }
        ?: error("设备没有可供游戏运行器使用的共享存储。")
    val sharedPath = shared.toPath()
    if (create) Files.createDirectories(sharedPath)
    require(Files.isDirectory(sharedPath, NOFOLLOW_LINKS)) { "游戏安装目录不可用。" }
    return sharedPath.toRealPath()
}

private fun galAndroidInstalls(context: PlatformContext, create: Boolean = false): Path {
    val base = galAndroidMediaRoot(context, create)
    // Keep the platform media mount as the trust anchor. Neither of the application-owned
    // descendants may redirect archive creation or reads to a different location.
    val kayo = base.resolve("Kayo")
    val install = kayo.resolve("Galgame")
    for (directory in listOf(kayo, install)) {
        if (create && !Files.exists(directory, NOFOLLOW_LINKS)) {
            try { Files.createDirectory(directory) } catch (_: java.nio.file.FileAlreadyExistsException) { }
        }
        require(Files.isDirectory(directory, NOFOLLOW_LINKS) && directory.toRealPath() == directory) {
            "游戏安装目录不可用。"
        }
    }
    return install
}
