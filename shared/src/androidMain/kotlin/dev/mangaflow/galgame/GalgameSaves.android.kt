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

internal actual val galSaveBackupsAvailable: Boolean = true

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

internal actual suspend fun createGalSaveBackup(context: PlatformContext, game: GalGame): GalSaveBackup =
    withContext(Dispatchers.IO) {
        val folder = androidGalSaveFolder(context, game)
        androidGalSnapshots(context, game.id).create(preRestore = false) { destination ->
            folder.copyTo(destination)
        }
    }

internal actual suspend fun restoreGalSaveBackup(
    context: PlatformContext,
    game: GalGame,
    confirmed: GalSaveBackup,
): GalSaveBackup = withContext(Dispatchers.IO) {
    val folder = androidGalSaveFolder(context, game)
    val snapshots = androidGalSnapshots(context, game.id)
    val (backup, payload) = snapshots.payload(confirmed.id)
    check(backup == confirmed) { "备份记录已变化，请刷新并重新确认。" }
    val original = folder.children(folder.root)
    check(original.all { it.canMove }) { "此目录不支持安全替换。可备份，请在文件管理器中选择其他存档目录以恢复。" }
    val protection = snapshots.create(preRestore = true) { destination -> folder.copyTo(destination) }
    folder.replaceFrom(payload, backup, original)
    protection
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
    check(key.isNotBlank() && key !in setOf("android", "android/data", "android/obb", "download", "documents", "dcim", "pictures") &&
        gameId != selected && gameId?.startsWith("$selected/") != true
    ) { "请选择该游戏的专用存档目录，避免备份或覆盖其他文件。" }
    return tree
}

private fun ContentResolver.hasSaveGrant(tree: Uri) = persistedUriPermissions.any {
    it.uri == tree && it.isReadPermission && it.isWritePermission
}

private fun androidGalSaveFolder(context: PlatformContext, game: GalGame): AndroidGalSaveFolder {
    val tree = androidGalSaveTree(game)
    val resolver = context.contentResolver
    check(resolver.hasSaveGrant(tree)) { "存档目录访问权限已失效，请重新选择。" }
    return AndroidGalSaveFolder(resolver, tree).also { it.requireWritableRoot() }
}

private data class SaveDocument(val id: String, val name: String, val mime: String, val flags: Int) {
    val directory: Boolean get() = mime == Document.MIME_TYPE_DIR
    val canMove: Boolean get() = flags and Document.FLAG_SUPPORTS_MOVE != 0
}

private class AndroidGalSaveFolder(private val resolver: ContentResolver, private val tree: Uri) {
    private val rootId = DocumentsContract.getTreeDocumentId(tree)
    val root: Uri = documentUri(rootId)
    private val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS)

    fun requireWritableRoot() {
        val entry = query(root).singleOrNull()
        check(entry != null && entry.directory && entry.flags and Document.FLAG_DIR_SUPPORTS_CREATE != 0) {
            "存档目录不可写，请重新选择。"
        }
    }

    fun children(parent: Uri): List<SaveDocument> =
        query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent)))

    suspend fun copyTo(destination: Path): GalSaveCopyLimit {
        val limit = GalSaveCopyLimit()
        val seen = hashSetOf(rootId)
        suspend fun copyDirectory(parent: Uri, target: Path, depth: Int) {
            check(depth <= 40) { "存档子目录层级过深。" }
            for (entry in children(parent)) {
                currentCoroutineContext().ensureActive()
                limit.visit()
                check(seen.add(entry.id) && safeGalSaveName(entry.name) &&
                    !entry.name.startsWith(AndroidRestorePrefix)
                ) { "存档目录含有重名、无效路径或尚未处理的恢复目录。" }
                val path = target.resolve(entry.name)
                val uri = documentUri(entry.id)
                if (entry.directory) copyDirectory(uri, Files.createDirectory(path), depth + 1)
                else {
                    requireNotNull(resolver.openInputStream(uri)) { "无法打开存档文件。" }.use { input ->
                        Files.newOutputStream(path).use { output -> copySaveBytes(input, output, limit) }
                    }
                    limit.addFile()
                }
            }
        }
        copyDirectory(root, destination, 0)
        return limit
    }

    suspend fun replaceFrom(source: Path, backup: GalSaveBackup, original: List<SaveDocument>) {
        val suffix = randomUuid()
        val pending = makeDirectory(root, "${AndroidRestorePrefix}new-$suffix")
        var previous: Uri? = null
        var preserveStaging = false
        try {
            val limit = GalSaveCopyLimit()
            copyFrom(source, pending, limit, 0)
            check(limit.matches(backup)) { "备份中的文件数量或大小已变化，未更改当前存档。" }
            val desired = children(pending)
            check(desired.all { it.canMove }) { "此目录不支持安全恢复。" }
            check(children(root).filterNot { it.id == DocumentsContract.getDocumentId(pending) }.toSet() == original.toSet()) {
                "存档目录在恢复期间发生变化，请退出游戏后重试。"
            }
            val prior = makeDirectory(root, "${AndroidRestorePrefix}previous-$suffix")
            previous = prior
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                val movedOld = mutableListOf<Uri>()
                val movedNew = mutableListOf<Uri>()
                try {
                    original.forEach { movedOld += move(it, root, prior) }
                    desired.forEach { movedNew += move(it, pending, root) }
                } catch (failure: Exception) {
                    val rollback = runCatching {
                        movedNew.asReversed().forEach { move(it, root, pending) }
                        movedOld.asReversed().forEach { move(it, prior, root) }
                    }
                    if (rollback.isFailure) {
                        preserveStaging = true
                        throw IOException("恢复未完成。原存档备份和所选目录内的恢复临时文件已保留。", failure)
                    }
                    throw IOException("无法替换存档。原始存档已放回，请退出游戏后重试。", failure)
                }
            }
        } finally {
            if (!preserveStaging) {
                runCatching { DocumentsContract.deleteDocument(resolver, pending) }
                previous?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            }
        }
    }

    private suspend fun copyFrom(source: Path, target: Uri, limit: GalSaveCopyLimit, depth: Int) {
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
                    copyFrom(path, makeDirectory(target, name), limit, depth + 1)
                } else {
                    check(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "备份含有不可恢复的文件。" }
                    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                        ?: "application/octet-stream"
                    val file = create(target, mime, name)
                    requireNotNull(resolver.openOutputStream(file, "w")) { "无法写入存档文件。" }.use { output ->
                        Files.newInputStream(path, NOFOLLOW_LINKS).use { input -> copySaveBytes(input, output, limit) }
                    }
                    limit.addFile()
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
                    add(SaveDocument(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getInt(3)))
                }
            }
        }
}

private const val AndroidRestorePrefix = ".kayo-save-restore-"

private fun safeGalSaveName(name: String): Boolean =
    name.isNotBlank() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.isISOControl() }

private suspend fun copySaveBytes(input: InputStream, output: OutputStream, limit: GalSaveCopyLimit) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count == -1) break
        limit.addBytes(count.toLong())
        output.write(buffer, 0, count)
    }
}
