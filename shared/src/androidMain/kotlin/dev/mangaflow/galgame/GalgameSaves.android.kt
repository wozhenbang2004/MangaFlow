package dev.mangaflow.galgame

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.webkit.MimeTypeMap
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.randomUuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE

internal actual val galSaveBackupsAvailable: Boolean = true

internal actual suspend fun galSaveRecoveryWarning(context: PlatformContext, game: GalGame): String? =
    withContext(Dispatchers.IO) {
        // Only a configured local SAF tree can contain an interrupted replacement.
        val tree = runCatching { androidGalSaveTree(game) }.getOrNull() ?: return@withContext null
        val resolver = context.contentResolver
        if (!resolver.hasSaveGrant(tree)) return@withContext null
        val folder = AndroidGalSaveFolder(resolver, tree)
        val pending = runCatching {
            folder.children(folder.root).any { it.directory && it.name.startsWith(AndroidRestorePrefix) }
        }.getOrDefault(false)
        if (pending) "存档目录留有未完成的恢复文件。请保留 .kayo-save-restore- 开头的目录，核对「恢复前」备份后在空目录恢复。"
        else null
    }

internal actual suspend fun prepareGalSaveFolder(context: PlatformContext, game: GalGame, uri: String): String =
    withContext(Dispatchers.IO) {
        val tree = androidGalSaveTree(game, uri)
        val resolver = context.contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        if (!resolver.hasSaveGrant(tree)) {
            try {
                resolver.takePersistableUriPermission(tree, flags)
            } catch (failure: SecurityException) {
                throw IOException("无法保留此目录的读写权限，请重新选择本机专用存档目录。", failure)
            }
        }
        AndroidGalSaveFolder(resolver, tree).requireWritableRoot()
        tree.toString()
    }

internal actual suspend fun galManagedFiles(context: PlatformContext, visibleGameIds: List<String>): GalManagedFiles? =
    readGalManagedFiles(visibleGameIds) {
        context.filesDir.toPath() to context.noBackupFilesDir.toPath()
    }

internal actual suspend fun readGalSaveBackups(context: PlatformContext, gameId: String): GalSaveInventory =
    withContext(Dispatchers.IO) { androidGalSnapshots(context, gameId).list() }

internal actual suspend fun readGalSaveContents(context: PlatformContext, game: GalGame): GalSaveContents =
    withContext(Dispatchers.IO) { androidGalSaveFolder(context, game).copyTo(null).reviewedContents() }

internal actual suspend fun createGalSaveBackup(
    context: PlatformContext, game: GalGame, processExitCode: Int?, reviewed: GalSaveContents?,
): GalSaveBackup =
    withContext(Dispatchers.IO) {
        val folder = androidGalSaveFolder(context, game)
        androidGalSnapshots(context, game.id).create(preRestore = false, edition = game.saveEdition(),
            localBinding = game.saveBinding()) { destination ->
            folder.copyTo(destination).also { it.verifyUpload(reviewed) }
        }
    }

internal actual suspend fun compareGalSaveBackup(
    context: PlatformContext, game: GalGame, confirmed: GalSaveBackup,
): GalRestoreReview = withContext(Dispatchers.IO) {
    val folder = androidGalSaveFolder(context, game)
    val (backup, payload) = androidGalSnapshots(context, game.id).payload(confirmed.id)
    check(backup == confirmed) { "备份记录已变化，请重新核对。" }
    check(folder.children(folder.root).all { it.canMove }) { "此目录不支持安全替换。" }
    folder.compare(payload, backup)
}

internal actual suspend fun restoreGalSaveBackup(
    context: PlatformContext,
    game: GalGame,
    confirmed: GalSaveBackup,
    review: GalRestoreReview,
): GalSaveBackup = withContext(Dispatchers.IO) {
    val folder = androidGalSaveFolder(context, game)
    val snapshots = androidGalSnapshots(context, game.id)
    val (backup, payload) = snapshots.payload(confirmed.id)
    check(backup == confirmed) { "备份记录已变化，请刷新并重新确认。" }
    val original = folder.children(folder.root)
    check(original.none { it.name.startsWith(AndroidRestorePrefix) }) { "检测到未完成的恢复，请先保留现场并核对「恢复前」备份。" }
    check(original.all { it.canMove }) { "此目录不支持安全替换。可备份，请在文件管理器中选择其他存档目录以恢复。" }
    folder.replaceFrom(payload, backup, original, review) { pendingId ->
        val protection = snapshots.create(preRestore = true, edition = game.saveEdition(),
            localBinding = game.saveBinding()) { destination ->
            folder.copyTo(destination, pendingId).also { it.verifyCurrent(review) }
        }
        val (record, saved) = snapshots.payload(protection.id)
        check(record == protection) { "无法确认「恢复前」备份，当前存档未改动。" }
        folder.checkProtection(saved, review)
        protection
    }
}

internal fun androidGalSnapshots(context: PlatformContext, gameId: String): GalSaveSnapshots =
    GalSaveSnapshots(context.filesDir.toPath().toRealPath(), gameId)

private fun androidGalSaveTree(game: GalGame, value: String? = game.saveFolderUri): Uri {
    val tree = value?.let(Uri::parse) ?: throw IllegalArgumentException("请先选择游戏的存档目录。")
    check(tree.scheme == "content" && tree.authority == "com.android.externalstorage.documents" &&
        DocumentsContract.isTreeUri(tree)
    ) { "请在系统选择器里选择本机存储或 SD 卡上的专用存档目录。" }
    val id = DocumentsContract.getTreeDocumentId(tree)
    val key = id.substringAfter(':', "").trimEnd('/').lowercase()
    val gameTree = game.folderUri?.let(Uri::parse)
    val gameId = gameTree?.takeIf { it.authority == tree.authority && DocumentsContract.isTreeUri(it) }
        ?.let(DocumentsContract::getTreeDocumentId)?.trimEnd('/')?.lowercase()
    val selected = id.trimEnd('/').lowercase()
    check(key.isNotBlank() && key.split('/').none { it.startsWith(AndroidRestorePrefix) } &&
        key !in setOf("android", "android/data", "android/obb", "download", "documents", "dcim", "pictures") &&
        gameId != selected && gameId?.startsWith("$selected/") != true
    ) { "请选择该游戏的专用存档目录，避免备份或覆盖其他文件。" }
    return tree
}

private fun ContentResolver.hasSaveGrant(tree: Uri) = persistedUriPermissions.any {
    it.uri == tree && it.isReadPermission && it.isWritePermission
}

internal fun hasAndroidGalSaveAccess(context: PlatformContext, game: GalGame): Boolean = try {
    androidGalSaveFolder(context, game)
    true
} catch (_: Exception) {
    false
}

private fun androidGalSaveFolder(context: PlatformContext, game: GalGame): AndroidGalSaveFolder {
    val tree = androidGalSaveTree(game)
    val resolver = context.contentResolver
    check(resolver.hasSaveGrant(tree)) { "存档目录访问权限已失效，请重新选择。" }
    return AndroidGalSaveFolder(resolver, tree).also { it.requireWritableRoot() }
}

private data class SaveDocument(val id: String, val name: String, val mime: String, val flags: Int, val size: Long?, val modified: Long?) {
    val directory: Boolean get() = mime == Document.MIME_TYPE_DIR
    val canMove: Boolean get() = flags and Document.FLAG_SUPPORTS_MOVE != 0
}

private class AndroidGalSaveFolder(private val resolver: ContentResolver, private val tree: Uri) {
    private val rootId = DocumentsContract.getTreeDocumentId(tree)
    val root: Uri = documentUri(rootId)
    private val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)

    fun requireWritableRoot() {
        val entry = query(root).singleOrNull()
        check(entry != null && entry.directory && entry.flags and Document.FLAG_DIR_SUPPORTS_CREATE != 0) {
            "存档目录不可写，请重新选择。"
        }
    }

    fun children(parent: Uri): List<SaveDocument> =
        query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent)))

    suspend fun compare(source: Path, backup: GalSaveBackup): GalRestoreReview {
        val selected = GalSaveCopyLimit(compare = true)
        copyFrom(source, null, selected, 0)
        check(selected.matches(backup)) { "备份内容校验失败。" }
        return selected.compareWith(copyTo(null, compare = true))
    }

    suspend fun checkProtection(payload: Path, review: GalRestoreReview) {
        val actual = GalSaveCopyLimit()
        copyFrom(payload, null, actual, 0)
        check(actual.reviewedContents() == review.current) { "「恢复前」备份校验失败，当前存档未改动。" }
    }

    suspend fun copyTo(
        destination: Path?, pendingId: String? = null, from: Uri = root, compare: Boolean = false, priorId: String? = null,
    ): GalSaveCopyLimit {
        val limit = GalSaveCopyLimit(compare)
        val seen = hashSetOf(DocumentsContract.getDocumentId(from))
        suspend fun copyDirectory(parent: Uri, target: Path?, depth: Int, prefix: String) {
            check(depth <= 40) { "存档子目录层级过深。" }
            for (entry in children(parent)) {
                currentCoroutineContext().ensureActive()
                if (depth == 0 && (entry.id == pendingId || entry.id == priorId) && entry.directory &&
                    entry.name.startsWith(AndroidRestorePrefix)) continue
                limit.visit()
                check(seen.add(entry.id) && safeGalSaveName(entry.name) &&
                    !entry.name.startsWith(AndroidRestorePrefix)
                ) { "存档目录含有重名、无效路径或尚未处理的恢复目录。" }
                val path = target?.resolve(entry.name)
                val relative = prefix + entry.name
                val uri = documentUri(entry.id)
                if (entry.directory) {
                    limit.addDirectory(relative)
                    copyDirectory(uri, path?.let { Files.createDirectory(it) }, depth + 1, "$relative/")
                } else {
                    requireNotNull(resolver.openInputStream(uri)) { "无法打开存档文件。" }.use { input ->
                        path?.let { Files.newOutputStream(it, CREATE_NEW, WRITE) }.use { output -> copySaveBytes(input, output, limit) }
                    }
                    limit.addFile(relative)
                }
            }
        }
        copyDirectory(from, destination, 0, "")
        return limit
    }

    suspend fun replaceFrom(
        source: Path, backup: GalSaveBackup, original: List<SaveDocument>, review: GalRestoreReview,
        protect: suspend (String) -> GalSaveBackup,
    ): GalSaveBackup {
        val suffix = randomUuid()
        val pending = makeDirectory(root, "${AndroidRestorePrefix}new-$suffix")
        var previous: Uri? = null
        var preserveStaging = false
        try {
            val limit = GalSaveCopyLimit()
            copyFrom(source, pending, limit, 0)
            limit.verifySelected(backup, review)
            // Verify the provider's actual output, not just bytes sent to its stream.
            copyTo(null, from = pending).verifySelected(backup, review)
            val desired = children(pending)
            check(desired.all { it.canMove }) { "此目录不支持安全恢复。" }
            // Snapshot the live tree only after staging. Exclude exactly our own directory,
            // and verify nested content against the review before the first provider move.
            val protection = protect(DocumentsContract.getDocumentId(pending))
            check(children(root).filterNot { it.id == DocumentsContract.getDocumentId(pending) }.toSet() == original.toSet()) {
                "存档目录在恢复期间发生变化，请退出游戏后重试。"
            }
            val prior = makeDirectory(root, "${AndroidRestorePrefix}previous-$suffix")
            previous = prior
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                val movedOld = mutableListOf<Uri>()
                val movedNew = mutableListOf<Uri>()
                val scratch = setOf(DocumentsContract.getDocumentId(pending), DocumentsContract.getDocumentId(prior))
                preserveStaging = true
                try {
                    original.forEach { movedOld += move(it, root, prior) }
                    // A writer could have touched a nested file during the safety copy.
                    copyTo(null, from = prior).verifyCurrent(review)
                    desired.forEach { movedNew += move(it, pending, root) }
                    val installed = children(root).filterNot { it.id in scratch }
                    check(installed.size == desired.size && installed.map { it.name to it.directory }.toSet() ==
                        desired.map { it.name to it.directory }.toSet()) { "恢复后存档清单不一致。" }
                } catch (failure: Exception) {
                    val rollback = runCatching {
                        movedNew.asReversed().forEach { move(it, root, pending) }
                        movedOld.asReversed().forEach { move(it, prior, root) }
                        // A provider can finish a move before returning an error. Do not discard
                        // either directory until every original top-level entry is back in place.
                        check(children(prior).isEmpty() && children(root).filterNot { it.id in scratch }.toSet() == original.toSet())
                    }
                    if (rollback.isFailure) {
                        preserveStaging = true
                        throw IOException("恢复未完成。原存档备份和所选目录内的恢复临时文件已保留。", failure)
                    }
                    // A provider may have copied instead of renamed a document. Do
                    // not delete the staged copy if an external writer changed it.
                    val stagingIntact = movedNew.isEmpty() || runCatching {
                        copyTo(null, from = pending).reviewedContents() == review.selected
                    }.getOrDefault(false)
                    if (!stagingIntact)
                        throw IOException("原存档已放回，恢复文件在移动时发生变化。请保留临时目录并核对。", failure)
                    preserveStaging = false
                    throw IOException("无法替换存档。原始存档已放回，请退出游戏后重试。", failure)
                }
            }
            // The move finished. Only remove the previous tree after independently
            // checking the actual provider output. On cancellation or a racing write
            // keep both trees, never replace the new live files a second time.
            try {
                val current = copyTo(null, pendingId = DocumentsContract.getDocumentId(pending),
                    priorId = DocumentsContract.getDocumentId(prior))
                check(current.reviewedContents() == review.selected && children(pending).isEmpty())
                // An open file descriptor can still refer to a moved original.
                check(copyTo(null, from = prior).reviewedContents() == review.current)
                preserveStaging = false
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                throw IOException("存档已替换，但最终校验未通过。原目录与「恢复前」备份已保留，请先核对。", failure)
            }
            return protection
        } finally {
            if (!preserveStaging) {
                runCatching { DocumentsContract.deleteDocument(resolver, pending) }
                previous?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            }
        }
    }

    private suspend fun copyFrom(source: Path, target: Uri?, limit: GalSaveCopyLimit, depth: Int, rootPath: Path = source) {
        check(depth <= 40) { "存档子目录层级过深。" }
        Files.newDirectoryStream(source).use { paths ->
            for (path in paths) {
                currentCoroutineContext().ensureActive()
                limit.visit()
                val name = path.fileName.toString()
                check(path.toRealPath() == path && safeGalSaveName(name) && !name.startsWith(AndroidRestorePrefix)) {
                    "备份包含不能安全恢复的文件。"
                }
                if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
                    limit.addDirectory(rootPath.relativize(path).joinToString("/"))
                    copyFrom(path, target?.let { makeDirectory(it, name) }, limit, depth + 1, rootPath)
                } else {
                    check(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "备份含有不可恢复的文件。" }
                    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                        ?: "application/octet-stream"
                    target?.let { requireNotNull(resolver.openOutputStream(create(it, mime, name), "w")) {
                        "无法写入存档文件。"
                    } }.use { output ->
                        Files.newInputStream(path, NOFOLLOW_LINKS).use { input -> copySaveBytes(input, output, limit) }
                    }
                    limit.addFile(rootPath.relativize(path).joinToString("/"))
                }
            }
        }
    }

    private fun makeDirectory(parent: Uri, name: String): Uri = create(parent, Document.MIME_TYPE_DIR, name)

    private fun create(parent: Uri, mime: String, name: String): Uri {
        val created = checkNotNull(DocumentsContract.createDocument(resolver, parent, mime, name)) { "无法创建恢复所需的文件。" }
        if (query(created).singleOrNull()?.name != name) {
            runCatching { DocumentsContract.deleteDocument(resolver, created) }
            throw IOException("存储服务改变了文件名，无法安全恢复。")
        }
        return created
    }

    private fun move(document: SaveDocument, from: Uri, to: Uri): Uri = move(documentUri(document.id), from, to)

    private fun move(document: Uri, from: Uri, to: Uri): Uri =
        checkNotNull(DocumentsContract.moveDocument(resolver, document, from, to)) { "存储服务不允许移动存档文件。" }

    private fun documentUri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private fun query(uri: Uri): List<SaveDocument> =
        requireNotNull(resolver.query(uri, columns, null, null, null)) { "无法读取存档目录。" }.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    check(size < 20_000) { "存档目录内容过多，请选择该游戏的专用存档目录。" }
                    add(SaveDocument(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getInt(3),
                        if (cursor.isNull(4)) null else cursor.getLong(4), if (cursor.isNull(5)) null else cursor.getLong(5)))
                }
            }
        }
}

private const val AndroidRestorePrefix = ".kayo-save-restore-"

private fun safeGalSaveName(name: String): Boolean =
    name.isNotBlank() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.isISOControl() }

private suspend fun copySaveBytes(input: InputStream, output: OutputStream?, limit: GalSaveCopyLimit) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count == -1) break
        limit.addBytes(buffer, count)
        output?.write(buffer, 0, count)
    }
}
