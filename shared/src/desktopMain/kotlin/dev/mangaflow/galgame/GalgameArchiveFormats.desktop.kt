package dev.mangaflow.galgame

import com.sun.jna.platform.win32.VersionUtil
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.concurrent.TimeUnit

private val rar4Signature = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
private val rar5Signature = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
private val rarListingSeparator = Regex("(?m)^----------\\r?$")
private val rarPosixMode = Regex("[bcdlps-][rwxstST-]{9}")
private const val rarListLimit = 32 * 1024 * 1024
private const val rarDiagnosticLimit = 8 * 1024

/**
 * 7-Zip decodes the selected member into a pipe. It never receives a destination
 * path, so construction of the extracted filesystem stays with GalExtractionTarget.
 */
internal fun extractGalRar(input: Path, password: String?, target: GalExtractionTarget) {
    target.checkActive()
    require(password == null || password.none { it == '\r' || it == '\n' || it == '\u0000' }) {
        "RAR 解压密码不能含换行或空字符。"
    }
    require(password == null || password.length <= 512) { "RAR 解压密码过长。" }
    val archive = input.toAbsolutePath().normalize()
    val format = rarFormat(archive)
    val engine = localRarEngine()
    val listing = ByteArrayOutputStream()
    val listResult = runRar(engine, listOf("l", "-slt", "-bso1", "-t$format", "--", archive.toString()),
        password, target) { bytes, count ->
        if (count > rarListLimit - listing.size()) throw IOException("RAR 目录超过读取上限。")
        listing.write(bytes, 0, count)
    }
    val text = listing.toString(Charsets.UTF_8.name())
    listResult.checkSuccess(password, directoryText = text.take(1024))
    val members = rarMembers(text)
    if (password == null && members.any { it.encrypted }) {
        throw IOException("此 RAR 游戏包需要解压密码。")
    }

    members.forEach { member ->
        target.checkActive()
        if (member.directory) target.directory(member.path)
        else target.file(member.path, member.size) { output ->
            val result = runRar(engine, listOf("x", "-so", "-bso0", "-y", "-spd", "-ssc",
                "-t$format", "-i!${member.path}", "--", archive.toString()), password, target) { bytes, count -> output.write(bytes, 0, count) }
            result.checkSuccess(password)
        }
    }
}

private fun rarFormat(archive: Path): String = Files.newInputStream(archive).use { stream ->
    val header = stream.readNBytes(rar5Signature.size)
    when {
        header.contentEquals(rar5Signature) -> "Rar5"
        header.take(rar4Signature.size).toByteArray().contentEquals(rar4Signature) -> "Rar"
        else -> throw IOException("游戏包缺少有效的 RAR 文件头。")
    }
}

private fun localRarEngine(): Path {
    if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
        throw IOException("此桌面平台暂未接入 RAR 解压引擎。")
    }
    val programFiles = sequenceOf("ProgramW6432", "ProgramFiles", "ProgramFiles(x86)")
        .mapNotNull(::absoluteEnvironmentPath)
        .distinct()
        .mapNotNull { root ->
            val directory = root.resolve("7-Zip")
            runCatching {
                val expected = directory.toRealPath()
                directory.resolve("7z.exe").toRealPath().takeIf { it.parent == expected }
            }.getOrNull()
        }
    val scoop = sequenceOf(absoluteEnvironmentPath("SCOOP"), absoluteEnvironmentPath("SCOOP_GLOBAL"),
        Path.of(System.getProperty("user.home")).resolve("scoop"))
        .filterNotNull()
        .distinct()
        .mapNotNull { root ->
            runCatching {
                val installed = root.resolve("apps").resolve("7zip").toRealPath()
                installed.resolve("current").resolve("7z.exe").toRealPath().takeIf { it.parent.parent == installed }
            }.getOrNull()
        }

    return (programFiles + scoop).firstOrNull { engine ->
        if (!engine.fileName.toString().equals("7z.exe", ignoreCase = true) ||
            !Files.isRegularFile(engine, NOFOLLOW_LINKS) ||
            !Files.isRegularFile(engine.resolveSibling("7z.dll"), NOFOLLOW_LINKS)) return@firstOrNull false
        runCatching {
            // The installed RAR decoder is selected explicitly. Never resolve a 7z command via PATH.
            val version = VersionUtil.getFileVersionInfo(engine.toString())
            version.fileVersionMajor > 26 || version.fileVersionMajor == 26 && version.fileVersionMinor >= 2
        }.getOrDefault(false)
    } ?: throw IOException("RAR 游戏包需要官方 7-Zip 26.02 或更新版本。安装后可从标准安装目录或已配置的 Scoop 目录使用。")
}

private fun absoluteEnvironmentPath(name: String): Path? =
    System.getenv(name)?.let { runCatching { Path.of(it).takeIf(Path::isAbsolute) }.getOrNull() }

private data class RarMember(val path: String, val size: Long?, val directory: Boolean, val encrypted: Boolean)

private fun rarMembers(listing: String): List<RarMember> {
    val separator = rarListingSeparator.find(listing) ?: throw IOException("无法读取 RAR 游戏包目录。")
    val members = mutableListOf<RarMember>()
    val fields = mutableMapOf<String, String>()
    fun finishMember() {
        if (fields.isEmpty()) return
        val path = fields["Path"] ?: throw IOException("RAR 文件目录缺少路径。")
        require(path.isNotBlank() && path.none { it.code < 32 || it == '"' }) { "RAR 文件路径无效。" }
        val attrs = fields["Attributes"].orEmpty()
        val mode = attrs.substringAfterLast(' ').takeIf(rarPosixMode::matches)?.first()
        val windowsAttributes = attrs.substringBefore(' ').takeUnless(rarPosixMode::matches).orEmpty()
        require(mode == null || mode == '-' || mode == 'd') { "RAR 游戏包中含有链接或特殊文件。" }
        require('L' !in windowsAttributes && fields["Alternate Stream"] != "+" &&
            sequenceOf("Symbolic Link", "Hard Link", "Copy Link").none { !fields[it].isNullOrBlank() }
        ) { "RAR 游戏包中含有链接或特殊文件。" }
        val directory = fields["Folder"] == "+" || 'D' in windowsAttributes || mode == 'd'
        val size = fields["Size"]?.toLongOrNull()?.takeIf { it >= 0 }
        if (!directory && size == null) throw IOException("RAR 文件目录缺少有效大小。")
        members += RarMember(path, size, directory, fields["Encrypted"] == "+")
        fields.clear()
    }

    for (line in listing.substring(separator.range.last + 1).lineSequence()) {
        if (line.isEmpty()) {
            finishMember()
        } else {
            val delimiter = line.indexOf(" = ")
            if (delimiter < 1 || fields.put(line.substring(0, delimiter), line.substring(delimiter + 3)) != null) {
                throw IOException("RAR 游戏包含有无效的文件目录。")
            }
        }
    }
    finishMember()
    return members
}

private data class RarProcessResult(val exitCode: Int, val diagnostics: String) {
    fun checkSuccess(password: String?, directoryText: String = "") {
        if (exitCode == 0) return
        val description = diagnostics + directoryText
        val protected = sequenceOf("wrong password", "enter password", "encrypted archive")
            .any { description.contains(it, ignoreCase = true) }
        if (protected && password == null) throw IOException("此 RAR 游戏包需要解压密码。")
        if (protected) throw IOException("RAR 解压密码不正确，请核对后重试。")
        throw IOException("无法读取 RAR 游戏包，请确认文件、密码以及所有分卷是否完整。")
    }
}

private fun runRar(
    engine: Path,
    args: List<String>,
    password: String?,
    target: GalExtractionTarget,
    onBytes: (ByteArray, Int) -> Unit,
): RarProcessResult {
    target.checkActive()
    val commands = listOf(engine.toString(), args[0], "-sccUTF-8", "-bd", "-bsp0", "-bse2") + args.drop(1)
    val process = ProcessBuilder(commands).directory(engine.parent.toFile()).start()
    try {
        // The CLI reads a UTF-8 password from redirected stdin on demand. No password arguments are used.
        val secret = password?.toByteArray(Charsets.UTF_8)
        try {
            process.outputStream.use { input ->
                if (secret != null) {
                    input.write(secret)
                    input.write('\n'.code)
                }
            }
        } catch (_: IOException) {
            // Plain archives can finish before reading the pipe; the process exit code is authoritative.
        } finally {
            secret?.fill(0)
        }

        val diagnostics = ByteArrayOutputStream()
        val buffer = ByteArray(128 * 1024)
        process.inputStream.use { output ->
            process.errorStream.use { error ->
                fun report(bytes: ByteArray, count: Int) {
                    diagnostics.write(bytes, 0, minOf(count, rarDiagnosticLimit - diagnostics.size()))
                }
                while (process.isAlive) {
                    target.checkActive()
                    error.readAvailable(buffer, ::report)
                    if (!output.readAvailable(buffer, onBytes)) process.waitFor(40, TimeUnit.MILLISECONDS)
                }
                while (output.readAvailable(buffer, onBytes)) target.checkActive()
                while (error.readAvailable(buffer, ::report)) target.checkActive()
            }
        }
        target.checkActive()
        return RarProcessResult(process.exitValue(), diagnostics.toString(Charsets.UTF_8.name()))
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
}

private fun InputStream.readAvailable(buffer: ByteArray, consumer: (ByteArray, Int) -> Unit): Boolean {
    val length = minOf(available(), buffer.size)
    if (length <= 0) return false
    val count = read(buffer, 0, length)
    if (count <= 0) return false
    consumer(buffer, count)
    return true
}
