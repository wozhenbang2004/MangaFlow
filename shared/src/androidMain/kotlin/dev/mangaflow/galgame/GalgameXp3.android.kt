package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption.READ
import java.security.MessageDigest

private val xp3Header = byteArrayOf(0x58, 0x50, 0x33, 0x0d, 0x0a, 0x20, 0x0a, 0x1a, 0x8b.toByte(), 0x67, 0x01)
private const val xp3Maximum = GAL_WEB_MAX_MIB * 1024L * 1024L
private const val standaloneXp3Required = "网页核心需要独立的 data.xp3；其他 XP3 或外置启动脚本需要不同的运行方式。"

private suspend fun singleGalXp3(files: AndroidGalGameFiles): AndroidGalGameEntry {
    val root = files.children()
    val data = root.singleOrNull { !it.directory && it.name.equals("data.xp3", ignoreCase = true) }
        ?: error(standaloneXp3Required)
    // The web core mounts one file. A separate archive, loose entry script or native TJS
    // plug-in cannot silently become part of this game's compatibility or save identity.
    val pending = ArrayDeque<AndroidGalGameEntry>()
    val visited = mutableSetOf<String>()
    var inspected = 0
    fun inspect(entries: List<AndroidGalGameEntry>) {
        for (entry in entries) {
            require(++inspected <= 80_000) { "游戏目录项目过多，无法确认是否为独立 XP3。" }
            if (entry.directory) {
                if (visited.add(entry.documentId ?: entry.path)) pending.addLast(entry)
            } else if (entry !== data) {
                require(!entry.name.endsWith(".xp3", true) && !entry.name.endsWith(".tjs", true) &&
                    !entry.name.endsWith(".ks", true) &&
                    !entry.name.endsWith(".tpm", true) && !entry.name.endsWith(".tpi", true)) { standaloneXp3Required }
            }
        }
    }
    inspect(root)
    while (pending.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        inspect(files.children(pending.removeFirst()))
    }
    return data
}

/** A known provider length can keep UI preflight cheap. An unknown length must be proved by
 * reading to EOF under the same bound, including for providers which return a pipe. */
private suspend fun readGalXp3(files: AndroidGalGameFiles, data: AndroidGalGameEntry,
    copy: ((ByteArray, Int) -> Unit)? = null): Long {
    val declared = files.size(data)
    val prefixSize = xp3Header.size + Long.SIZE_BYTES
    fun checkSize(bytes: Long) = require(bytes in (prefixSize + 9L)..xp3Maximum) {
        "网页核心需要不超过 ${GAL_WEB_MAX_MIB} MB 的完整 data.xp3。"
    }
    if (declared != null) checkSize(declared)
    val job = currentCoroutineContext()
    return DataInputStream(files.open(data).buffered(64 * 1024)).use { input ->
        val header = ByteArray(prefixSize)
        input.readFully(header)
        require(xp3Header.indices.all { header[it] == xp3Header[it] }) { "data.xp3 未通过吉里吉里档案头检查。" }
        // Kirikiri reads the little-endian 64-bit first index pointer immediately after the
        // signature. Even an uncompressed index needs its flag and eight-byte length.
        val index = ByteBuffer.wrap(header, xp3Header.size, Long.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN).long
        require(index in prefixSize.toLong()..((declared ?: xp3Maximum) - 9L)) { "data.xp3 的目录索引不在档案范围内。" }
        if (copy == null && declared != null) return@use declared
        copy?.invoke(header, header.size)
        val buffer = ByteArray(128 * 1024)
        var size = header.size.toLong()
        while (true) {
            job.ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            size += read
            require(size <= xp3Maximum) { "data.xp3 超过网页核心的 ${GAL_WEB_MAX_MIB} MB 限制。" }
            copy?.invoke(buffer, read)
        }
        checkSize(size)
        require(index <= size - 9L && (declared == null || size == declared)) { "data.xp3 不完整或长度发生变化，请重试。" }
        size
    }
}

internal suspend fun checkGalWebGameData(context: PlatformContext, text: String): Unit = withContext(Dispatchers.IO) {
    val files = androidGalGameFiles(context, text)
    readGalXp3(files, singleGalXp3(files))
    Unit
}

/** The private, unlinked snapshot is the exact byte sequence that owns this edition's
 * origin. Positional reads give parallel WebView GETs independent cursors. */
internal class GalWebGameData internal constructor(
    val sha256: String,
    val length: Long,
    private val bytes: FileChannel,
    private val checkAccess: () -> Unit,
) : Closeable {
    fun open(): InputStream {
        checkAccess()
        check(bytes.isOpen) { "游戏会话已结束。" }
        return object : InputStream() {
            private var position = 0L
            private var closed = false
            private val single = ByteArray(1)

            override fun read(): Int = if (read(single, 0, 1) < 0) -1 else single[0].toInt() and 0xff

            override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
                if (closed) throw IOException("游戏资源已关闭。")
                if (offset < 0 || count < 0 || count > buffer.size - offset) throw IndexOutOfBoundsException()
                if (count == 0) return 0
                if (position >= length) return -1
                val read = bytes.read(ByteBuffer.wrap(buffer, offset, minOf(count.toLong(), length - position).toInt()), position)
                if (read > 0) position += read
                return read
            }

            override fun close() { closed = true }
        }
    }

    override fun close() { bytes.close() }
}

internal suspend fun prepareGalWebGameData(context: PlatformContext, folderUri: String): GalWebGameData {
    var retained: FileChannel? = null
    try {
        return withContext(Dispatchers.IO) {
            val files = androidGalGameFiles(context, folderUri)
            val entry = singleGalXp3(files)
            val temporary = Files.createTempFile(context.cacheDir.toPath(), "gal-xp3-", ".tmp")
            try {
                val reader = FileChannel.open(temporary, READ)
                retained = reader
                val digest = MessageDigest.getInstance("SHA-256")
                val length = Files.newOutputStream(temporary).buffered(128 * 1024).use { output ->
                    // Android keeps both descriptors alive after unlink. Process death cannot leave a game copy behind.
                    Files.delete(temporary)
                    readGalXp3(files, entry) { chunk, count ->
                        output.write(chunk, 0, count)
                        digest.update(chunk, 0, count)
                    }
                }
                val hash = digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
                files.checkAccess()
                GalWebGameData(hash, length, reader, files::checkAccess)
            } finally { Files.deleteIfExists(temporary) }
        }
    } catch (failure: Throwable) {
        retained?.close()
        throw failure
    }
}
