package dev.mangaflow.galgame

import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.Paths
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale
import java.util.UUID

private const val MaxExtractedBytes = 96L * 1024 * 1024 * 1024
private const val FreeSpaceReserve = 256L * 1024 * 1024
private const val MaxArchiveEntries = 80_000
private val preparedDirectory = Regex("game-[0-9a-f-]{36}")
private val reservedArchiveName = Regex("(?i)(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³]|CONIN\\$|CONOUT\\$)")

internal class GalExtractionTarget(
    private val root: Path,
    private val diskBudget: Long,
    private val ensureActive: () -> Unit,
    private val onProgress: (Long) -> Unit,
) {
    private val filePaths = HashSet<String>()
    private var entries = 0
    private var total = 0L
    private var lastReport = monotonicTimeMillis()

    fun checkActive() = ensureActive()

    fun checkCapacity(additionalBytes: Long) {
        check(additionalBytes >= 0) { "压缩包声明了无效的文件大小。" }
        check(additionalBytes <= MaxExtractedBytes - total) { "游戏包解压后超过 96 GiB 上限。" }
        check(additionalBytes <= diskBudget - total) {
            "解压需要 ${galArchiveGiB(total + additionalBytes)}，${root.root} 可用于解压的空间为 ${galArchiveGiB(diskBudget)}。"
        }
    }

    fun directory(path: String) {
        Files.createDirectories(resolve(path.trimEnd('/', '\\')))
    }

    fun file(path: String, expectedBytes: Long?, write: (OutputStream) -> Unit) {
        val dest = resolve(path)
        val key = root.relativize(dest).toString().lowercase(Locale.ROOT)
        check(filePaths.add(key)) { "压缩包中存在重名文件。" }
        expectedBytes?.let(::checkCapacity)
        Files.createDirectories(dest.parent)
        var count = 0L
        Files.newOutputStream(dest, WRITE, CREATE_NEW).buffered(128 * 1024).use { output ->
            val limited = object : OutputStream() {
                override fun write(byte: Int) {
                    record(1)
                    output.write(byte)
                }

                override fun write(bytes: ByteArray, offset: Int, length: Int) {
                    record(length)
                    output.write(bytes, offset, length)
                }

                private fun record(length: Int) {
                    checkActive()
                    checkCapacity(length.toLong())
                    count += length
                    check(expectedBytes == null || count <= expectedBytes) { "解压文件超过声明的大小。" }
                    total += length
                    val now = monotonicTimeMillis()
                    if (now - lastReport >= 200) {
                        onProgress(total)
                        lastReport = now
                    }
                }
            }
            write(limited)
        }
        check(expectedBytes == null || count == expectedBytes) { "解压文件不完整。" }
    }

    private fun resolve(path: String): Path {
        checkActive()
        check(++entries <= MaxArchiveEntries) { "压缩包内的文件数量超过上限。" }
        val relative = galRelativePath(path)?.takeIf { it.length <= 768 && it.count { ch -> ch == '/' } <= 24 }
            ?: error("压缩包中含有无效的文件路径。")
        val segments = relative.split('/')
        check(segments.all { part -> part.length <= 220 && part.last() != '.' && part.last() != ' ' &&
            part.none { it in "<>\"|?*" } && !reservedArchiveName.matches(part.substringBefore('.').trimEnd()) }) {
            "压缩包中含有系统保留或不安全的文件名。"
        }
        return root.resolve(relative)
    }

    fun finish() {
        check(filePaths.isNotEmpty()) { "压缩包没有可导入的文件。" }
        onProgress(total)
    }
}

private fun galArchiveGiB(bytes: Long): String =
    String.format(Locale.ROOT, "%.2f GiB", bytes / 1_073_741_824.0)

internal suspend fun unpackGalPackage(
    input: Path,
    extension: String,
    password: String?,
    destination: Path,
    onProgress: (Long) -> Unit,
): Path {
    Files.createDirectories(destination)
    val root = destination.toRealPath()
    check(root == destination.toAbsolutePath().normalize() && Files.isDirectory(root, NOFOLLOW_LINKS)) {
        "游戏安装目录不可用。"
    }
    val job = currentCoroutineContext()
    val space = Files.getFileStore(root).usableSpace - FreeSpaceReserve
    check(space > 0) { "游戏安装目录剩余空间不足。" }
    val temp = Files.createTempDirectory(root, ".extract-")
    var published = false
    try {
        val target = GalExtractionTarget(temp, space, job::ensureActive, onProgress)
        when (extension) {
            "zip" -> readGalZip(input, password, target)
            "7z" -> readGalSevenZip(input, password, target)
            "rar" -> extractGalRar(input, password, target)
            else -> error("游戏包格式不支持直接解压。")
        }
        target.finish()
        job.ensureActive()
        val gameDir = findGalArchiveRoot(temp)
        val ready = root.resolve("game-${UUID.randomUUID()}")
        try {
            Files.move(temp, ready, ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp, ready)
        }
        published = true
        return ready.resolve(temp.relativize(gameDir))
    } catch (failure: PasswordRequiredException) {
        throw IllegalArgumentException("此游戏包需要解压密码。", failure)
    } catch (failure: ZipException) {
        val message = if (failure.type == ZipException.Type.WRONG_PASSWORD) "解压密码缺失或不正确。"
            else "ZIP 游戏包损坏、密码不正确或缺少分卷。"
        throw IllegalArgumentException(message, failure)
    } finally {
        if (!published) runCatching { deleteGalPreparedTree(temp) }
    }
}

private fun readGalZip(input: Path, password: String?, target: GalExtractionTarget) {
    val secret = password?.toCharArray()
    try {
        ZipFile(input.toFile(), secret).use { archive ->
            val entries = archive.fileHeaders
            check(entries.size <= MaxArchiveEntries) { "压缩包内的文件数量超过上限。" }
            var declared = 0L
            for (entry in entries) {
                target.checkActive()
                if (entry.isDirectory) continue
                check(entry.uncompressedSize >= 0) { "压缩包声明了无效的文件大小。" }
                check(entry.uncompressedSize <= MaxExtractedBytes - declared) { "游戏包解压后超过 96 GiB 上限。" }
                declared += entry.uncompressedSize
            }
            target.checkCapacity(declared)
            for (entry in entries) {
                val attributes = entry.externalFileAttributes
                val posixType = (attributes.getOrNull(3)?.toInt() ?: 0) and 0xf0
                check(posixType == 0 || posixType == 0x40 || posixType == 0x80) { "压缩包中含有链接或特殊文件。" }
                if (entry.isDirectory) target.directory(entry.fileName)
                else target.file(entry.fileName, entry.uncompressedSize) { output ->
                    archive.getInputStream(entry).use { stream -> stream.copyTo(output, 128 * 1024) }
                }
            }
        }
    } finally {
        secret?.fill('\u0000')
    }
}

private fun readGalSevenZip(input: Path, password: String?, target: GalExtractionTarget) {
    val secret = password?.toCharArray()
    try {
        SevenZFile.builder().setFile(input.toFile()).setMaxMemoryLimitKiB(256 * 1024).setPassword(secret).get().use { archive ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                target.checkActive()
                val entry = archive.nextEntry ?: break
                check(!entry.isAntiItem) { "游戏包中含有删除指令。" }
                if (entry.hasWindowsAttributes) {
                    val type = (entry.windowsAttributes ushr 16) and 0xf000
                    check(type == 0 || type == 0x4000 || type == 0x8000) { "压缩包中含有链接或特殊文件。" }
                }
                if (entry.isDirectory) target.directory(entry.name)
                else target.file(entry.name, entry.size) { output ->
                    while (true) {
                        val count = archive.read(buffer)
                        if (count < 0) break
                        if (count > 0) output.write(buffer, 0, count)
                    }
                }
            }
        }
    } finally {
        secret?.fill('\u0000')
    }
}

private fun findGalArchiveRoot(staging: Path): Path {
    var folder = staging
    repeat(4) {
        val entries = Files.newDirectoryStream(folder).use { it.toList() }
        val dirs = entries.filter { Files.isDirectory(it, NOFOLLOW_LINKS) && it.fileName.toString() != "__MACOSX" }
        val hasGameFiles = entries.any { entry ->
            val name = entry.fileName.toString().lowercase()
            Files.isRegularFile(entry, NOFOLLOW_LINKS) && (name in setOf("0.txt", "00.txt", "script_version.txt") ||
                name.substringAfterLast('.', "") !in setOf("txt", "md", "nfo", "url", "jpg", "jpeg", "png", "webp"))
        }
        if (dirs.size != 1 || hasGameFiles) return folder
        folder = dirs.single()
    }
    return folder
}

internal suspend fun describeGalExtraction(destination: Path, gameDir: Path, fileName: String): GalPreparedPackage {
    val title = fileName.substringBeforeLast('.').take(160)
    val installedRoot = destination.resolve(destination.relativize(gameDir).getName(0))
    val paths = mutableListOf<String>()
    val directories = ArrayDeque<Pair<Path, Int>>()
    directories.addLast(gameDir to 0)
    val job = currentCoroutineContext()
    while (directories.isNotEmpty() && paths.size < 10_000) {
        val (root, depth) = directories.removeFirst()
        Files.newDirectoryStream(root).use { entries ->
            for (entry in entries) {
                job.ensureActive()
                if (paths.size >= 10_000) break
                if (depth < 5 && Files.isDirectory(entry, NOFOLLOW_LINKS)) {
                    directories.addLast(entry to depth + 1)
                } else if (Files.isRegularFile(entry, NOFOLLOW_LINKS)) {
                    paths += gameDir.relativize(entry).joinToString("/")
                }
            }
        }
    }
    fun artwork(vararg names: String): String? = paths.firstOrNull { relative ->
        val leaf = relative.substringAfterLast('/').lowercase()
        leaf.substringBeforeLast('.') in names && leaf.substringAfterLast('.') in setOf("jpg", "jpeg", "png", "webp")
    }?.let { gameDir.resolve(it).toUri().toString() }
    val executables = rankGalExecutables(paths, title)
    val folder = GalFolder(gameDir.toUri().toString(), title, detectGalEngine(paths), executables,
        artwork("cover", "poster", "folder", "封面"), artwork("banner", "artwork", "background", "横幅"),
        preferredWindowsExecutable = suggestedGalExecutable(executables, title, paths))
    return GalPreparedPackage(folder, installedRoot.toUri().toString())
}

internal fun galPreparedRoot(destination: Path, installedRoot: String): Path? = runCatching {
    val root = destination.toRealPath()
    val path = Paths.get(java.net.URI(installedRoot))
    path.takeIf { it.parent == root && preparedDirectory.matches(it.fileName.toString()) &&
        Files.isDirectory(it, NOFOLLOW_LINKS) && it.toRealPath() == it }
}.getOrNull()

internal fun deleteGalPreparedTree(root: Path) {
    Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
            Files.delete(file)
            return FileVisitResult.CONTINUE
        }

        override fun postVisitDirectory(dir: Path, error: java.io.IOException?): FileVisitResult {
            if (error != null) throw error
            Files.delete(dir)
            return FileVisitResult.CONTINUE
        }
    })
}
