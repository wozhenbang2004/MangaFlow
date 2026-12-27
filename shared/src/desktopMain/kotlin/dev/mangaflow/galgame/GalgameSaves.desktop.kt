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
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes

internal actual val galSaveBackupsAvailable: Boolean get() = galPlatformAvailable

// A second process must not reuse the same save tree while a previous replacement is
// unresolved. This name is only a locator. Never trust or delete an existing staging folder.
private fun desktopRestoreStage(target: Path): Path = target.resolveSibling(
    ".kayo-save-restore-" + galBackupDirectoryName(target.toString().lowercase()).take(24))

internal actual suspend fun galSaveRecoveryWarning(context: PlatformContext, game: GalGame): String? =
    withContext(Dispatchers.IO) {
        val path = game.saveFolderUri ?: return@withContext null
        val target = runCatching { Path.of(URI(path)).toAbsolutePath().normalize() }.getOrNull()
            ?: return@withContext null
        val stage = desktopRestoreStage(target)
        if (Files.exists(stage, NOFOLLOW_LINKS))
            "上次恢复尚未清理。请先保留存档旁的 ${stage.fileName} 目录，核对其中的 previous 和「恢复前」备份，确认后将临时目录移到别处。"
        else null
    }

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
        desktopGalSnapshots(context, game.id).create(preRestore = false, edition = game.saveEdition(),
            localBinding = game.saveBinding()) { copyDesktopSave(source, it) }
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
    val staging = desktopRestoreStage(target)
    check(Files.notExists(staging, NOFOLLOW_LINKS)) { "存档旁留有恢复目录，请先核对「恢复前」备份并保留原文件。" }
    Files.createDirectory(staging)
    val oldFolder = staging.resolve("previous")
    var keepStaging = false
    var installed = false
    try {
        val restored = Files.createDirectory(staging.resolve("restored"))
        check(copyDesktopSave(payload, restored).matches(backup)) { "备份内容校验失败，未更改当前存档。" }
        val protection = snapshots.create(preRestore = true, edition = game.saveEdition(),
            localBinding = game.saveBinding()) { copyDesktopSave(target, it) }
        currentCoroutineContext().ensureActive()
        Files.move(target, oldFolder, ATOMIC_MOVE)
        try {
            check(Files.notExists(target, NOFOLLOW_LINKS)) { "目标目录已被重新创建。" }
            Files.move(restored, target, ATOMIC_MOVE)
            installed = true
        } catch (failure: Exception) {
            try {
                check(Files.notExists(target, NOFOLLOW_LINKS)) { "目标目录已变化。" }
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
        if (!keepStaging && (installed || Files.notExists(oldFolder, NOFOLLOW_LINKS))) discardGalSaveTemporary(staging)
    }
}

internal fun desktopGalSnapshots(context: PlatformContext, id: String): GalSaveSnapshots =
    GalSaveSnapshots(Files.createDirectories(Path.of(context.dataRoot)).toRealPath(), id)

internal fun hasDesktopGalSaveAccess(context: PlatformContext, game: GalGame): Boolean = try {
    desktopGalSaveFolder(context, game, checkOnly = true)
    true
} catch (_: Exception) {
    false
}

private fun desktopGalSaveFolder(
    context: PlatformContext, game: GalGame, value: String? = game.saveFolderUri, checkOnly: Boolean = false,
): Path {
    val selected = value?.let { runCatching { Path.of(URI(it)).toAbsolutePath().normalize() }.getOrNull() }
        ?: throw IllegalArgumentException("请先选择游戏的存档目录。")
    check(Files.isDirectory(selected, NOFOLLOW_LINKS) && selected.toRealPath() == selected &&
        Files.isReadable(selected) && Files.isWritable(selected)
    ) { "存档目录不可读写，或指向了另一处位置。请重新选择。" }
    val root = Path.of(context.dataRoot)
    val appDir = (if (checkOnly) root else Files.createDirectories(root)).toRealPath()
    val home = Path.of(System.getProperty("user.home")).toRealPath()
    val commonRoots = listOf("APPDATA", "LOCALAPPDATA", "PROGRAMDATA", "ProgramFiles").mapNotNull { key ->
        System.getenv(key)?.let { runCatching { Path.of(it).toRealPath() }.getOrNull() }
    } + listOf(home.resolve("Desktop"), home.resolve("Documents"), home.resolve("Downloads"), home.resolve("AppData"))
    val gameDir = game.folderUri?.let { runCatching { Path.of(URI(it)).toRealPath() }.getOrNull() }
    check(selected.parent != null && selected.none { it.toString().startsWith(".kayo-save-restore-", true) } &&
        !home.startsWith(selected) && selected !in commonRoots &&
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
            check(directory.toRealPath() == directory) { "存档目录中含有链接，请选择实际存档目录。" }
            if (directory != source) {
                limit.visit()
                Files.createDirectory(destination.resolve(source.relativize(directory)))
            }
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
                Files.newOutputStream(copy, CREATE_NEW, WRITE).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        job.ensureActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        limit.addBytes(buffer, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            Files.setLastModifiedTime(copy, attrs.lastModifiedTime())
            limit.addFile(source.relativize(file).joinToString("/"))
            return FileVisitResult.CONTINUE
        }
    })
    return limit
}
