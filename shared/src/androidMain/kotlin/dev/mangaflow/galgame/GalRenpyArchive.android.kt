package dev.mangaflow.galgame

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.InflaterInputStream

/** Read the standard RPA directory as data. No pickle constructors or game Python run on Android. */
internal suspend fun inspectGalRenpyArchive(stream: InputStream): Boolean = stream.buffered().use { input ->
    val header = buildString {
        while (length < 100) {
            val c = input.read()
            if (c == '\n'.code) break
            require(c in 32..126) { "RPA 包头无效。" }
            append(c.toChar())
        }
    }
    val match = Regex("""RPA-(?:2\.0|3\.0) ([0-9a-fA-F]{8,16})(?: [0-9a-fA-F]{8})?\s*""").matchEntire(header)
        ?: error("这个作品使用了未识别的 RPA 封装。")
    var remaining = (match.groupValues[1].toLongOrNull(16) ?: error("RPA 目录偏移无效。")) - header.length - 1L
    require(remaining in 0..256L * 1024L * 1024L) { "RPA 目录超出内置网页核心的范围。" }
    while (remaining > 0) {
        currentCoroutineContext().ensureActive()
        val n = input.skip(remaining)
        if (n > 0) remaining -= n
        else { require(input.read() >= 0) { "RPA 文件不完整。" }; remaining-- }
    }
    val bytes = ByteArrayOutputStream()
    val block = ByteArray(16384)
    InflaterInputStream(input).use { index ->
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = index.read(block)
            if (n < 0) break
            require(bytes.size() + n <= 12 * 1024 * 1024) { "RPA 文件索引过大。" }
            bytes.write(block, 0, n)
        }
    }
    val data = bytes.toByteArray()
    var pos = 0
    var script = false
    var entries = 0
    fun take(length: Int): Int {
        require(length >= 0 && length <= data.size - pos) { "RPA 文件索引损坏。" }
        val start = pos
        pos += length
        return start
    }
    fun number(width: Int): Int {
        val start = take(width)
        var n = 0L
        for (i in 0 until width) n = n or ((data[start + i].toLong() and 255) shl (i * 8))
        require(n in 0..Int.MAX_VALUE.toLong()) { "RPA 文件索引损坏。" }
        return n.toInt()
    }
    fun name(length: Int) {
        val start = take(length)
        if (length !in 2..4096) return
        val item = String(data, start, length, Charsets.ISO_8859_1).lowercase()
        if (item.any { it.code < 32 }) return
        if (item.endsWith(".rpy") || item.endsWith(".rpyc")) script = true
        require(!item.endsWith(".pyd") && !item.endsWith(".dll") && !item.endsWith(".dylib") &&
            !item.endsWith(".so") && !item.endsWith(".exe") && !item.endsWith(".node") &&
            !(item.endsWith(".whl") && !item.endsWith("-none-any.whl"))) {
            "作品档案内含需要桌面环境的原生模块。"
        }
    }
    while (pos < data.size) {
        if (++entries % 1024 == 0) currentCoroutineContext().ensureActive()
        when (val op = number(1)) {
            // Protocol 2/3/4 primitive string and byte records used for filenames and tiny prefixes.
            0x58, 0x54, 0x42 -> name(number(4))
            0x55, 0x43, 0x8c -> name(number(1))
            0x4a, 0x6a, 0x72 -> take(4)
            0x4d -> take(2)
            0x4b, 0x68, 0x71, 0x80 -> take(1)
            0x8a -> take(number(1))
            0x8b -> take(number(4))
            0x95 -> take(8)
            0x2e -> { require(pos == data.size) { "RPA 索引结尾无效。" }; return@use script }
            // Tuple, list, dictionary, mark, get/set items, memo and empty/small scalar opcodes.
            0x28, 0x29, 0x4e, 0x5d, 0x7d, 0x61, 0x65, 0x64, 0x6c, 0x73, 0x74, 0x75,
            0x85, 0x86, 0x87, 0x88, 0x89, 0x94 -> Unit
            // Python 3 writing protocol 2 represents byte prefixes with _codecs.encode and REDUCE.
            // Consume names and opcodes only. The Android inspector never calls them.
            0x63 -> repeat(2) {
                do { require(pos < data.size) { "RPA 索引不完整。" } } while (number(1) != 10)
            }
            0x52, 0x93 -> Unit
            else -> error("该 RPA 使用了不受支持的文件索引格式 ($op)。")
        }
    }
    error("RPA 索引缺少结束标记。")
}
