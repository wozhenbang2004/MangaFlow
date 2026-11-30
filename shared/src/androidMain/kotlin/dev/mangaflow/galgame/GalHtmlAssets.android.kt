package dev.mangaflow.galgame

import android.content.Context
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

internal data class GalHtmlMember(val path: String, val offset: Long, val length: Long)

/** Preserve exact names and case-insensitive lookup only for unambiguous children, as in the source tree. */
internal class GalHtmlIndex {
    private val entries = HashMap<String, GalHtmlMember?>()
    private val aliases = HashMap<String, String?>()

    fun add(path: String, member: GalHtmlMember?) {
        require(path !in entries) { "游戏目录含有重名文件或目录，无法确定资源版本。" }
        entries[path] = member
        val alias = path.substringBeforeLast('/', "") + "/" + path.substringAfterLast('/').lowercase(Locale.ROOT)
        aliases[alias] = if (alias in aliases) null else path
    }

    fun find(path: String): GalHtmlMember? {
        if (path in entries) return entries[path]
        var parent = ""
        for (name in path.split('/')) {
            val candidate = if (parent.isEmpty()) name else "$parent/$name"
            parent = if (candidate in entries) candidate else aliases["$parent/${name.lowercase(Locale.ROOT)}"] ?: return null
        }
        return entries[parent]
    }
}

internal class GalHtmlAccessLost(cause: Exception) : IOException("原游戏目录的读取授权已失效，请返回作品重新选择目录。", cause)

/** Every response uses a positional read on this session's read-only, unlinked private file. */
internal class GalHtmlAssets(
    val identity: String,
    private val source: AndroidGalGameFiles,
    private val index: GalHtmlIndex,
    private val input: FileInputStream,
) : Closeable {
    fun checkAccess() {
        try { source.checkAccess() } catch (failure: Exception) {
            runCatching { close() }
            throw GalHtmlAccessLost(failure)
        }
    }

    fun find(path: String) = index.find(path)

    fun open(member: GalHtmlMember, first: Long = 0, size: Long = member.length): InputStream {
        require(first in 0..member.length && size in 0..(member.length - first))
        val channel = input.channel
        return object : InputStream() {
            private var offset = member.offset + first
            private var left = size
            private val single = ByteArray(1)

            override fun read(): Int = if (read(single, 0, 1) < 0) -1 else single[0].toInt() and 255

            override fun read(bytes: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                if (left == 0L) return -1
                val buffer = ByteBuffer.wrap(bytes, off, minOf(len.toLong(), left).toInt())
                val n = channel.read(buffer, offset)
                if (n <= 0) throw IOException("游戏资源快照已不可读取。")
                offset += n
                left -= n
                return n
            }

            override fun skip(n: Long): Long {
                val skipped = n.coerceIn(0L, left)
                offset += skipped
                left -= skipped
                return skipped
            }

            override fun available() = minOf(left, Int.MAX_VALUE.toLong()).toInt()
            override fun close() { left = 0 }
        }
    }

    override fun close() = input.close()
}

private val htmlFileLock = Any()

private fun openHtmlFile(root: File): Pair<FileOutputStream, FileInputStream> = synchronized(htmlFileLock) {
    check(root.isDirectory || root.mkdirs()) { "无法创建本地游戏的临时目录，请检查剩余空间。" }
    // A crash between create and unlink can leave only an empty file. No live session uses a name.
    root.listFiles()?.filter { it.isFile && it.name.startsWith("session-") && it.name.endsWith(".part") }?.forEach { it.delete() }
    val temp = File.createTempFile("session-", ".part", root)
    var writer: FileOutputStream? = null
    var reader: FileInputStream? = null
    try {
        val output = FileOutputStream(temp).also { writer = it }
        val input = FileInputStream(temp).also { reader = it }
        check(temp.delete()) { "无法隔离本地游戏的临时文件。" }
        output to input
    } catch (failure: Throwable) {
        try { writer?.close() } finally {
            try { reader?.close() } finally { temp.delete() }
        }
        throw failure
    }
}

internal suspend fun prepareGalHtmlAssets(context: Context, files: AndroidGalGameFiles, layout: GalHtmlLayout,
    expectedScripts: String): GalHtmlAssets {
    var retained: FileInputStream? = null
    try {
        return withContext(Dispatchers.IO) {
            val dir = File(context.noBackupFilesDir, "gal-html-runtime")
            val (output, input) = try { openHtmlFile(dir) }
                catch (failure: IOException) { throw IOException("无法创建游戏快照，请检查设备剩余空间后重试。", failure) }
            retained = input
            val index = GalHtmlIndex()
            val identity = output.use { writeGalHtmlAssets(it, input, dir, files, layout.base, index) }
            val assets = GalHtmlAssets(identity, files, index, input)
            val checked = inspectGalHtmlScripts(layout) { path ->
                assets.find(path)?.let { entry -> GalHtmlInput(entry.length) { assets.open(entry) } }
            }
            check(checked.identity == expectedScripts) {
                checked.limitation ?: "游戏入口或插件已变化，请返回作品详情重新识别。"
            }
            assets.checkAccess()
            assets
        }
    } catch (failure: Throwable) {
        retained?.close()
        throw failure
    }
}

private suspend fun writeGalHtmlAssets(output: FileOutputStream, reader: FileInputStream, directory: File,
    files: AndroidGalGameFiles, base: String, index: GalHtmlIndex): String = coroutineScope {
    val hash = MessageDigest.getInstance("SHA-256")
    val contentHash = MessageDigest.getInstance("SHA-256")
    val directories = ArrayDeque(listOf(base))
    val buffer = ByteArray(128 * 1024)
    val inputSlot = AtomicReference<InputStream?>()
    val job = currentCoroutineContext()
    val cancelReading = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
        try { awaitCancellation() } finally {
            // The SAF provider can still be blocked in open/read. Release our disk space independently.
            if (!job.isActive) {
                runCatching { output.close() }
                runCatching { reader.close() }
            }
            runCatching { inputSlot.getAndSet(null)?.close() }
        }
    }
    var count = 0
    var offset = 0L
    var untilSpaceCheck = 0L
    try {
        while (directories.isNotEmpty()) {
            val children = files.children(directories.removeFirst()).sortedBy { it.name }
            for (entry in children) {
                job.ensureActive()
                require(++count <= 100_000) { "游戏文件过多，无法确认此发行版。" }
                if (entry.name.startsWith('.')) continue
                val path = if (base.isEmpty()) entry.path else entry.path.removePrefix("$base/")
                if (entry.directory) {
                    index.add(path, null)
                    directories.addLast(entry.path)
                    continue
                }
                if (entry.name.substringAfterLast('.').lowercase(Locale.ROOT) in galHtmlBlockedExtensions) continue
                val start = offset
                contentHash.reset()
                files.open(entry).use { source ->
                    inputSlot.set(source)
                    while (true) {
                        job.ensureActive()
                        val n = source.read(buffer)
                        if (n < 0) break
                        if (untilSpaceCheck < n) {
                            files.checkAccess()
                            val free = directory.usableSpace
                            check(free >= n) { "设备空间不足，无法准备本地游戏快照。请释放空间后再试。" }
                            untilSpaceCheck = minOf(free, 8L * 1024 * 1024)
                        }
                        try { output.write(buffer, 0, n) }
                        catch (error: IOException) { throw IOException("无法写入游戏快照，请检查设备剩余空间后重试。", error) }
                        contentHash.update(buffer, 0, n)
                        offset += n
                        untilSpaceCheck -= n
                    }
                    inputSlot.compareAndSet(source, null)
                }
                val size = offset - start
                require(entry.length == null || entry.length == 0L || size == entry.length) { "游戏文件在读取时变化，请重新准备。" }
                index.add(path, GalHtmlMember(path, start, size))
                hash.update(path.toByteArray(Charsets.UTF_8))
                hash.update(0.toByte())
                hash.update(contentHash.digest())
            }
        }
        files.checkAccess()
        hash.digest().joinToString("") { "%02x".format(it) }
    } finally { cancelReading.cancel() }
}
