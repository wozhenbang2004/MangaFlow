package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URI
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.attribute.BasicFileAttributes

internal actual val galSaveBackupsAvailable: Boolean get() = galPlatformAvailable

internal actual suspend fun prepareGalSaveFolder(context: PlatformContext, game: GalGame, uri: String): String =
    withContext(Dispatchers.IO) { desktopGalSaveFolder(context, game, uri).toUri().toString() }

internal actual suspend fun galManagedFiles(context: PlatformContext, visibleGameIds: List<String>): GalManagedFiles? =
    readGalManagedFiles(visibleGameIds) {
        Path.of(context.dataRoot) to null
    }

internal actual suspend fun readGalSaveBackups(context: PlatformContext, gameId: String): GalSaveInventory =
    withContext(Dispatchers.IO) { desktopGalSnapshots(context, gameId).list() }

internal actual suspend fun createGalSaveBackup(context: PlatformContext, game: GalGame): GalSaveBackup =
    withContext(Dispatchers.IO) {
        val source = desktopGalSaveFolder(context, game)
        desktopGalSnapshots(context, game.id).create(preRestore = false) { copyDesktopSave(source, it) }
    }

internal actual suspend fun restoreGalSaveBackup(
    context: PlatformContext,
    game: GalGame,
    confirmed: GalSaveBackup,
): GalSaveBackup = withContext(Dispatchers.IO) {
    val target = desktopGalSaveFolder(context, game)
    val snapshots = desktopGalSnapshots(context, game.id)
    val (backup, payload) = snapshots.payload(confirmed.id)
    check(backup == confirmed) { "备份记录已变化，请刷新并重新确认。" }
    val staging = Files.createTempDirectory(target.parent, ".kayo-save-restore-")
    val oldFolder = staging.resolve("previous")
    var keepStaging = false
    try {
        val restored = Files.createDirectory(staging.resolve("restored"))
        check(copyDesktopSave(payload, restored).matches(backup)) { "备份中的文件数量或大小已变化，未更改当前存档。" }
        val protection = snapshots.create(preRestore = true) { copyDesktopSave(target, it) }
        currentCoroutineContext().ensureActive()
        Files.move(target, oldFolder, ATOMIC_MOVE)
        try {
            Files.move(restored, target, ATOMIC_MOVE)
        } catch (failure: Exception) {
            try {
                Files.move(oldFolder, target, ATOMIC_MOVE)
            } catch (rollbackFailure: Exception) {
                keepStaging = true
                failure.addSuppressed(rollbackFailure)
                throw IOException("恢复未完成。原始存档仍在 ${oldFolder}，请保留该目录。", failure)
            }
            throw IOException("无法替换存档目录。原始存档已放回，请退出游戏后重试。", failure)
        }
        protection
    } finally {
        if (!keepStaging) discardGalSaveTemporary(staging)
    }
}

internal fun desktopGalSnapshots(context: PlatformContext, id: String): GalSaveSnapshots =
    GalSaveSnapshots(Files.createDirectories(Path.of(context.dataRoot)).toRealPath(), id)

private fun desktopGalSaveFolder(context: PlatformContext, game: GalGame, value: String? = game.saveFolderUri): Path {
    val selected = value?.let { runCatching { Path.of(URI(it)).toAbsolutePath().normalize() }.getOrNull() }
        ?: throw IllegalArgumentException("请先选择游戏的存档目录。")
    check(Files.isDirectory(selected, NOFOLLOW_LINKS) && selected.toRealPath() == selected &&
        Files.isReadable(selected) && Files.isWritable(selected)
    ) { "存档目录不可读写，或指向了另一处位置。请重新选择。" }
    val appDir = Files.createDirectories(Path.of(context.dataRoot)).toRealPath()
    val home = Path.of(System.getProperty("user.home")).toRealPath()
    val commonRoots = listOf("APPDATA", "LOCALAPPDATA", "PROGRAMDATA", "ProgramFiles").mapNotNull { key ->
        System.getenv(key)?.let { runCatching { Path.of(it).toRealPath() }.getOrNull() }
    } + listOf(home.resolve("Desktop"), home.resolve("Documents"), home.resolve("Downloads"), home.resolve("AppData"))
    val gameDir = game.folderUri?.let { runCatching { Path.of(URI(it)).toRealPath() }.getOrNull() }
    check(selected.parent != null && !home.startsWith(selected) && selected !in commonRoots &&
        !appDir.startsWith(selected) && !selected.startsWith(appDir) && gameDir?.startsWith(selected) != true
    ) { "请选择该游戏的专用存档目录，避免备份或覆盖其他文件。" }
    return selected
}

private suspend fun copyDesktopSave(source: Path, destination: Path): GalSaveCopyLimit {
    val job = currentCoroutineContext()
    val limit = GalSaveCopyLimit()
    Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(directory: Path, attrs: BasicFileAttributes): FileVisitResult {
            job.ensureActive()
            limit.visit()
            check(directory.toRealPath() == directory) { "存档目录中含有链接，请选择实际存档目录。" }
            if (directory != source) Files.createDirectory(destination.resolve(source.relativize(directory)))
            return FileVisitResult.CONTINUE
        }

        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
            job.ensureActive()
            limit.visit()
            check(attrs.isRegularFile && !attrs.isSymbolicLink && file.toRealPath() == file) {
                "存档目录中含有链接或不可备份的文件。"
            }
            val copy = destination.resolve(source.relativize(file))
            Files.newInputStream(file, NOFOLLOW_LINKS).use { input ->
                Files.newOutputStream(copy).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        job.ensureActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        limit.addBytes(count.toLong())
                        output.write(buffer, 0, count)
                    }
                }
            }
            Files.setLastModifiedTime(copy, attrs.lastModifiedTime())
            limit.addFile()
            return FileVisitResult.CONTINUE
        }
    })
    return limit
}
