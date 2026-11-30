package dev.mangaflow.galgame

import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.Os
import android.system.OsConstants
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale

private val galEntryColumns = arrayOf(
    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
    DocumentsContract.Document.COLUMN_MIME_TYPE,
    DocumentsContract.Document.COLUMN_SIZE,
)

internal class AndroidGalGameEntry internal constructor(
    internal val owner: AndroidGalGameFiles,
    val path: String,
    val directory: Boolean,
    val length: Long?,
    internal val documentId: String? = null,
) {
    val name: String get() = path.substringAfterLast('/')
}

private class GalDirectoryListing(val entries: List<AndroidGalGameEntry>) {
    private val names = entries.groupBy { it.name.lowercase(Locale.ROOT) }

    fun child(name: String): AndroidGalGameEntry? {
        val matches = names[name.lowercase(Locale.ROOT)] ?: return null
        val exact = matches.filter { it.name == name }
        return if (exact.isEmpty()) matches.singleOrNull() else exact.singleOrNull()
    }
}

private fun validGalName(name: String): Boolean = name.isNotEmpty() && name != "." && name != ".." &&
    name.none { it == '/' || it == '\\' || it == ':' || it.isISOControl() }

private fun gameProcFd(descriptor: ParcelFileDescriptor): Path = Paths.get("/proc/self/fd", descriptor.fd.toString())

/** Open first, then verify the descriptor itself. The proc path pins the parent directory for
 * child lookups and prevents a renamed intermediate directory from redirecting the next open. */
private fun galOpenDescriptor(path: Path, directory: Boolean): ParcelFileDescriptor {
    val flags = OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or OsConstants.O_NONBLOCK or
        if (directory) OsConstants.O_DIRECTORY else 0
    val raw = Os.open(path.toString(), flags, 0)
    try {
        val mode = Os.fstat(raw).st_mode
        require(if (directory) OsConstants.S_ISDIR(mode) else OsConstants.S_ISREG(mode)) { "游戏资源类型不受支持。" }
        return ParcelFileDescriptor.dup(raw)
    } finally { Os.close(raw) }
}

internal suspend fun androidGalGameFiles(context: PlatformContext, folderUri: String): AndroidGalGameFiles =
    withContext(Dispatchers.IO) { AndroidGalGameFiles.from(context, folderUri) }

/** One read-only game root. SAF document IDs are provider-owned and are never derived from names. */
internal class AndroidGalGameFiles private constructor(
    private val context: PlatformContext,
    private val tree: Uri?,
    private val managed: Path?,
    rootDocumentId: String?,
) {
    private val root = AndroidGalGameEntry(this, "", true, null, rootDocumentId)
    private val lists = LinkedHashMap<Pair<String, String?>, GalDirectoryListing>(16, .75f, true)
    private var cachedEntries = 0

    companion object {
        internal fun from(context: PlatformContext, location: String): AndroidGalGameFiles {
            val uri = Uri.parse(location)
            if (uri.scheme == "file") {
                val folder = managedGalgameFolder(context, location) ?: error("此目录不属于当前 Kayo 的受管安装，或已移动。")
                return AndroidGalGameFiles(context.applicationContext, null, folder, null)
            }
            require(uri.scheme == "content" && !uri.authority.isNullOrBlank() && DocumentsContract.isTreeUri(uri) &&
                uri.query == null && uri.fragment == null) { "请在系统选择器中授权游戏目录。" }
            val id = DocumentsContract.getTreeDocumentId(uri)
            require(DocumentsContract.buildTreeDocumentUri(uri.authority!!, id) == uri) { "请选择完整的游戏目录。" }
            val files = AndroidGalGameFiles(context.applicationContext, uri, null, id)
            files.checkAccess()
            val document = DocumentsContract.buildDocumentUriUsingTree(uri, id)
            val directory = context.contentResolver.query(document, arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE),
                null, null, null)?.use { it.moveToFirst() && it.getString(0) == DocumentsContract.Document.MIME_TYPE_DIR }
            require(directory == true) { "游戏目录已移动，或读取授权已失效。" }
            return files
        }
    }

    internal fun checkAccess() {
        if (tree != null) require(context.contentResolver.persistedUriPermissions.any { it.isReadPermission && it.uri == tree }) {
            "游戏文件夹的持久读取授权已失效，请重新选择。"
        } else require(managed != null && managedGalgameFolder(context, managed.toUri().toString()) == managed) {
            "游戏的本机安装目录已移动或失效。"
        }
    }

    private fun managedDescriptor(entry: AndroidGalGameEntry): ParcelFileDescriptor {
        val folder = checkNotNull(managed)
        val base = galAndroidMediaRoot(context)
        require(folder.startsWith(base) && folder != base)
        val names = base.relativize(folder).map(Path::toString) +
            (if (entry.path.isEmpty()) emptyList() else entry.path.split('/'))
        var descriptor = galOpenDescriptor(base, directory = true)
        try {
            names.forEachIndexed { index, name ->
                require(validGalName(name))
                val previous = descriptor
                descriptor = galOpenDescriptor(gameProcFd(previous).resolve(name), index < names.lastIndex || entry.directory)
                previous.close()
            }
            return descriptor
        } catch (failure: Throwable) {
            descriptor.close()
            throw failure
        }
    }

    private suspend fun listing(parent: AndroidGalGameEntry): GalDirectoryListing {
        val key = parent.path to parent.documentId
        synchronized(lists) { lists[key]?.let { return it } }
        val job = currentCoroutineContext()
        val entries = mutableListOf<AndroidGalGameEntry>()
        var inspected = 0
        fun child(name: String): String {
            job.ensureActive()
            require(++inspected <= 80_000) { "单个游戏目录项目过多，无法完整核对。" }
            require(validGalName(name)) { "目录含有无法作为游戏资源寻址的名称。" }
            val path = if (parent.path.isEmpty()) name else "${parent.path}/$name"
            require(path.length <= 1024) { "游戏资源相对路径过长。" }
            return path
        }
        if (tree != null) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, checkNotNull(parent.documentId))
            context.contentResolver.query(children, galEntryColumns, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val path = child(cursor.getString(1).orEmpty())
                    val id = cursor.getString(0)?.takeIf(String::isNotBlank) ?: error("系统文件提供方未返回游戏资源标识。")
                    val directory = cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                    val length = if (directory || cursor.isNull(3)) null else cursor.getLong(3).takeIf { it >= 0 }
                    entries += AndroidGalGameEntry(this, path, directory, length, id)
                }
            } ?: error("无法读取已授权的游戏目录。")
        } else managedDescriptor(parent).use { descriptor ->
            Files.newDirectoryStream(gameProcFd(descriptor)).use { files ->
                for (file in files) {
                    val path = child(file.fileName.toString())
                    val info = Files.readAttributes(file, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                    require(!info.isSymbolicLink) { "游戏目录中存在符号链接，无法作为受管资源读取。" }
                    if (info.isDirectory || info.isRegularFile) entries += AndroidGalGameEntry(this, path, info.isDirectory,
                        if (info.isRegularFile) info.size() else null)
                }
            }
        }
        val result = GalDirectoryListing(entries)
        synchronized(lists) {
            lists[key]?.let { return it }
            // A session can browse large installations without retaining every catalogue it has seen.
            while (lists.isNotEmpty() && (lists.size >= 48 || cachedEntries + entries.size > 80_000)) {
                val oldest = lists.entries.iterator()
                cachedEntries -= oldest.next().value.entries.size
                oldest.remove()
            }
            lists[key] = result
            cachedEntries += entries.size
        }
        return result
    }

    private suspend fun find(path: String): AndroidGalGameEntry? {
        if (path.isEmpty()) return root
        if (path.length > 1024) return null
        val parts = path.split('/')
        if (!parts.all(::validGalName)) return null
        var current = root
        for (part in parts) {
            if (!current.directory) return null
            current = listing(current).child(part) ?: return null
        }
        return current
    }

    suspend fun children(directory: String = ""): List<AndroidGalGameEntry> = withContext(Dispatchers.IO) {
        checkAccess()
        val parent = find(directory)?.takeIf { it.directory } ?: error("游戏资源目录已移动或名称不唯一。")
        listing(parent).entries
    }

    internal suspend fun children(directory: AndroidGalGameEntry): List<AndroidGalGameEntry> = withContext(Dispatchers.IO) {
        require(directory.owner === this@AndroidGalGameFiles && directory.directory)
        checkAccess()
        listing(directory).entries
    }

    suspend fun resolve(relativePath: String): AndroidGalGameEntry? = withContext(Dispatchers.IO) {
        checkAccess()
        find(relativePath)
    }

    /** Blocking by design: WebView and companion providers supply their own I/O threads. */
    fun open(entry: AndroidGalGameEntry): InputStream {
        require(entry.owner === this && !entry.directory && entry.path.isNotEmpty())
        checkAccess()
        if (tree != null) {
            val document = DocumentsContract.buildDocumentUriUsingTree(tree, checkNotNull(entry.documentId))
            return context.contentResolver.openInputStream(document) ?: error("无法打开游戏资源。")
        }
        return ParcelFileDescriptor.AutoCloseInputStream(managedDescriptor(entry))
    }

    fun size(entry: AndroidGalGameEntry): Long? {
        require(entry.owner === this && !entry.directory)
        entry.length?.let { return it }
        checkAccess()
        val source = tree ?: return null
        val document = DocumentsContract.buildDocumentUriUsingTree(source, checkNotNull(entry.documentId))
        return try {
            context.contentResolver.openAssetFileDescriptor(document, "r")?.use { fd -> fd.length.takeIf { it >= 0 } }
        } catch (_: java.io.IOException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
    }
}
