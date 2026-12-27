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

internal actual suspend fun readGalSaveContents(context: PlatformContext, game: GalGame): GalSaveContents =
    withContext(Dispatchers.IO) {
        val source = desktopGalSaveFolder(context, game, checkOnly = true)
        check(Files.notExists(desktopRestoreStage(source), NOFOLLOW_LINKS)) { "请先核对上次未完成的恢复。" }
        copyDesktopSave(source, null).reviewedContents()
    }

internal actual suspend fun createGalSaveBackup(
    context: PlatformContext, game: GalGame, processExitCode: Int?, reviewed: GalSaveContents?,
): GalSaveBackup =
    withContext(Dispatchers.IO) {
        val source = desktopGalSaveFolder(context, game)
        desktopGalSnapshots(context, game.id).create(preRestore = false, edition = game.saveEdition(),
            localBinding = game.saveBinding(), processExitCode = processExitCode) { target ->
            copyDesktopSave(source, target).also { it.verifyUpload(reviewed) }
        }
    }

internal actual suspend fun compareGalSaveBackup(
    context: PlatformContext, game: GalGame, confirmed: GalSaveBackup,
): GalRestoreReview = withContext(Dispatchers.IO) {
    val target = desktopGalSaveFolder(context, game, checkOnly = true)
    check(Files.notExists(desktopRestoreStage(target), NOFOLLOW_LINKS)) { "请先核对上次未完成的恢复。" }
    val snapshots = GalSaveSnapshots(Path.of(context.dataRoot).toRealPath(), game.id)
    val (backup, payload) = snapshots.payload(confirmed.id)
    check(confirmed == backup) { "备份记录已变化，请重新核对。" }
    val source = copyDesktopSave(payload, null, compare = true)
    check(source.matches(backup)) { "备份内容校验失败。" }
    source.compareWith(copyDesktopSave(target, null, compare = true))
}

internal actual suspend fun restoreGalSaveBackup(
    context: PlatformContext,
    game: GalGame,
    confirmed: GalSaveBackup,
    review: GalRestoreReview,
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
        copyDesktopSave(payload, restored).verifySelected(backup, review)
        copyDesktopSave(restored, null).verifySelected(backup, review)
        val protection = snapshots.create(preRestore = true, edition = game.saveEdition(),
            localBinding = game.saveBinding()) { destination ->
            copyDesktopSave(target, destination).also { it.verifyCurrent(review) }
        }
        val (record, saved) = snapshots.payload(protection.id)
        check(record == protection && copyDesktopSave(saved, null).reviewedContents() == review.current) {
            "「恢复前」备份校验失败，当前存档未改动。"
        }
        currentCoroutineContext().ensureActive()
        Files.move(target, oldFolder, ATOMIC_MOVE)
        try {
            // A writer could have touched a nested file during the safety copy.
            copyDesktopSave(oldFolder, null).verifyCurrent(review)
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
                throw IOException("恢复未完成。请保留存档旁的 ${staging.fileName} 目录，核对其中的 previous 和「恢复前」备份。", failure)
            }
            throw IOException("无法替换存档目录。原始存档已放回，请退出游戏后重试。", failure)
        }
        // Do not roll back over a directory that may already contain newer writes.
        // Keep previous and the safety snapshot until the final tree is verified.
        keepStaging = true
        try {
            check(copyDesktopSave(target, null).reviewedContents() == review.selected)
            // A runner may retain a writable handle across a directory rename.
            check(copyDesktopSave(oldFolder, null).reviewedContents() == review.current)
            keepStaging = false
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw IOException("存档已替换，但最终校验未通过。原目录与「恢复前」备份已保留，请先核对。", failure)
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

/** A null destination walks and hashes the same validated paths without opening an output. */
private suspend fun copyDesktopSave(source: Path, destination: Path?, compare: Boolean = false): GalSaveCopyLimit {
    val job = currentCoroutineContext()
    val limit = GalSaveCopyLimit(compare)
    Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(directory: Path, attrs: BasicFileAttributes): FileVisitResult {
            job.ensureActive()
            check(directory.toRealPath() == directory) { "存档目录中含有链接，请选择实际存档目录。" }
            if (directory != source) {
                limit.visit()
                val relative = source.relativize(directory)
                limit.addDirectory(relative.joinToString("/"))
                if (destination != null) Files.createDirectory(destination.resolve(relative))
            }
            return FileVisitResult.CONTINUE
        }

        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
            job.ensureActive()
            limit.visit()
            check(attrs.isRegularFile && !attrs.isSymbolicLink && file.toRealPath() == file) {
                "存档目录中含有链接或不可备份的文件。"
            }
            val copy = destination?.resolve(source.relativize(file))
            Files.newInputStream(file, NOFOLLOW_LINKS).use { input ->
                copy?.let { Files.newOutputStream(it, CREATE_NEW, WRITE) }.use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        job.ensureActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        limit.addBytes(buffer, count)
                        output?.write(buffer, 0, count)
                    }
                }
            }
            if (copy != null) Files.setLastModifiedTime(copy, attrs.lastModifiedTime())
            limit.addFile(source.relativize(file).joinToString("/"))
            return FileVisitResult.CONTINUE
        }
    })
    return limit
}
