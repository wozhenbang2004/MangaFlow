package dev.mangaflow.galgame

import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Shell32Util
import dev.mangaflow.data.plugins.publicPluginUrl
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.platformHttpClient
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.RandomAccessFile
import java.net.URI
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat

private const val GalDownloadDirectory = "galgame-downloads"
private val GalRedirects = setOf(301, 302, 303, 307, 308)
private val GalReservedFilename = Regex("(?i)(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³]|CONIN\\$|CONOUT\\$)")
private val GalExpectedDigest = Regex("[a-fA-F0-9]{64}")
private val WindowsInstallerHeader = HexFormat.of().parseHex("d0cf11e0a1b11ae1")

internal actual suspend fun downloadGalPackage(
    context: PlatformContext,
    item: GalDirectDownload,
    onPublished: (GalDownloadedFile) -> Unit,
    onProgress: suspend (received: Long, total: Long?) -> Unit,
): GalDownloadedFile = withContext(Dispatchers.IO) {
    check(galPlatformAvailable && item.platform == GalDownloadPlatform.WINDOWS) { "此安装包不适用于当前平台。" }
    val filename = galWindowsFilename(item.fileName)
    val expected = item.sha256?.also { require(GalExpectedDigest.matches(it)) { "下载来源提供的校验值无效。" } }
    val digest = MessageDigest.getInstance("SHA-256")
    var completed: GalPackageInfo? = null
    var target = publicPluginUrl(item.url)
    val route = DownloadRoutingStore.get(context).sourceSnapshot("galgame-download")
    val directory = galPackageDirectory(context, create = true)
    val temporary = Files.createTempFile(directory, ".mangaflow-galgame-", ".part")
    try {
        // Reuse the application's route and the protected DNS/socket engine for every redirect.
        val client = platformHttpClient(http1Only = false, route = route, observeRelayTraffic = true, publicMediaOnly = true) {
            expectSuccess = false
            followRedirects = false
            install(HttpTimeout) {
                connectTimeoutMillis = 20_000L
                socketTimeoutMillis = 45_000L
                requestTimeoutMillis = 6L * 60L * 60L * 1000L
            }
        }
        try {
            onProgress(0L, null)
            var redirects = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val address = target.toString()
                checkGalPackageRequest(target.host, target.port)
                val privateHeaders = if (redirects == 0) item.webSession?.headersFor(address) else null
                val next = client.prepareGet(address) {
                    headers.append("Accept-Encoding", "identity")
                    privateHeaders?.forEach { (name, value) -> headers.append(name, value) }
                }
                    .execute { response ->
                        val status = response.status.value
                        if (status in GalRedirects) {
                            check(redirects < 7) { "下载重定向次数过多。" }
                            val location = response.headers["Location"] ?: error("下载来源没有提供重定向地址。")
                            val resolved = target.resolve(location) ?: error("下载重定向地址无效。")
                            return@execute publicPluginUrl(resolved.toString())
                        }
                        checkGalPackageResponse(target.host, target.port, status, response.headers["Retry-After"], response.headers["Date"])
                        check(response.headers["Content-Range"] == null) { "下载来源返回了不完整的文件。" }
                        val encoding = response.headers["Content-Encoding"]
                        check(encoding.isNullOrBlank() || encoding.equals("identity", true)) {
                            "下载来源没有提供原始安装包字节。"
                        }
                        val mime = response.headers["Content-Type"]?.substringBefore(';')?.trim()?.lowercase()
                        check(mime != "text/html" && mime != "application/xhtml+xml" && mime != "application/json" &&
                            mime != "application/problem+json") {
                            "下载来源返回了网页，请重新打开作品的官方下载入口。"
                        }
                        val sizeText = response.headers["Content-Length"]
                        val total = sizeText?.toLongOrNull()
                        check(sizeText == null || total != null && total in 1L..GAL_PACKAGE_LIMIT) {
                            "文件长度无效或超出 64 GiB 下载上限。"
                        }
                        val space = Files.getFileStore(directory).usableSpace
                        check(total == null || space <= 0L || total <= space) { "游戏包下载目录的剩余空间不足。" }
                        onProgress(0L, total)
                        val stream = response.bodyAsChannel()
                        val buffer = ByteArray(64 * 1024)
                        var received = 0L
                        var reportedAt = monotonicTimeMillis()
                        BufferedOutputStream(Files.newOutputStream(temporary)).use { output ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = stream.readAvailable(buffer, 0, buffer.size)
                                if (count < 0) break
                                if (count == 0) continue
                                received += count
                                check(received <= GAL_PACKAGE_LIMIT && (total == null || received <= total)) {
                                    "接收到的文件超过声明长度或下载上限。"
                                }
                                output.write(buffer, 0, count)
                                digest.update(buffer, 0, count)
                                val now = monotonicTimeMillis()
                                if (now - reportedAt >= 170L) {
                                    onProgress(received, total)
                                    reportedAt = now
                                }
                            }
                            stream.closedCause?.let { throw it }
                        }
                        check(received > 0L && (total == null || received == total)) { "下载未接收到完整文件。" }
                        val actual = HexFormat.of().formatHex(digest.digest())
                        check(expected == null || actual.equals(expected, ignoreCase = true)) { "SHA-256 校验不一致，游戏包已丢弃。" }
                        completed = GalPackageInfo(received, actual)
                        onProgress(received, total)
                        null
                    }
                if (next == null) break
                target = next
                redirects++
            }
        } finally {
            client.close()
        }
        currentCoroutineContext().ensureActive()
        check(galPackageDirectory(context, create = false) == directory) { "游戏包下载目录已变化。" }
        val info = checkNotNull(completed)
        check(Files.size(temporary) == info.bytes) { "下载文件不完整。" }
        val finished = publishGalPackage(temporary, directory, filename)
        GalDownloadedFile(finished.toUri().toString(), finished.fileName.toString(),
            bytes = info.bytes, sha256 = info.sha256, sourceChecked = expected != null).also(onPublished)
    } finally {
        runCatching { Files.deleteIfExists(temporary) }
    }
}

internal actual suspend fun inspectGalDownloadedFile(
    context: PlatformContext, file: GalDownloadedFile, verifyContent: Boolean,
): GalPackageInfo? = withContext(Dispatchers.IO) {
    val path = readableGalPackage(context, file) ?: return@withContext null
    try {
        val size = Files.size(path).takeIf { it > 0L } ?: return@withContext null
        if (!verifyContent || file.sha256 == null || file.bytes != null && file.bytes != size) GalPackageInfo(size)
        else Files.newInputStream(path, NOFOLLOW_LINKS).use { it.galPackageInfo(file.bytes) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

internal actual fun openGalDownloadedFile(context: PlatformContext, file: GalDownloadedFile): Boolean = runCatching {
    if (galBinaryPlatform(file.fileName) != GalDownloadPlatform.WINDOWS ||
        !GalDownloadPlatform.WINDOWS.acceptsGalResourceName(file.fileName)) return false
    val localFile = readableGalPackage(context, file) ?: return false
    val command = when (localFile.fileName.toString().substringAfterLast('.', "").lowercase()) {
        "exe" -> {
            if (!isWindowsExecutable(localFile)) return false
            ProcessBuilder(localFile.toString()).directory(localFile.parent.toFile())
        }
        "msi" -> {
            val valid = Files.newInputStream(localFile).use { it.readNBytes(WindowsInstallerHeader.size) }
                .contentEquals(WindowsInstallerHeader)
            if (!valid) return false
            val system = Path.of(Shell32Util.getKnownFolderPath(KnownFolders.FOLDERID_System)).toRealPath()
            val installer = system.resolve("msiexec.exe")
            if (!Files.isRegularFile(installer, NOFOLLOW_LINKS) || installer.toRealPath() != installer) return false
            ProcessBuilder(installer.toString(), "/i", localFile.toString(), "/qf", "/norestart")
                .directory(system.toFile())
        }
        else -> return false
    }
    val process = command.redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD).start()
    runCatching { process.outputStream.close() }
    true
}.getOrDefault(false)

private fun isWindowsExecutable(path: Path): Boolean = RandomAccessFile(path.toFile(), "r").use { binary ->
    if (binary.length() < 64 || binary.readUnsignedShort() != 0x4D5A) return@use false
    binary.seek(0x3C)
    val pe = Integer.toUnsignedLong(Integer.reverseBytes(binary.readInt()))
    if (pe !in 64L..(binary.length() - 26L)) return@use false
    binary.seek(pe)
    if (binary.readInt() != 0x50450000) return@use false
    binary.skipBytes(18)
    val characteristics = java.lang.Short.reverseBytes(binary.readShort()).toInt()
    val format = java.lang.Short.reverseBytes(binary.readShort()).toInt()
    // A PE executable (32-bit or 64-bit) must have the executable flag and cannot be a DLL.
    (characteristics and 0x2002) == 0x0002 && (format == 0x10B || format == 0x20B)
}

private fun galPackageDirectory(context: PlatformContext, create: Boolean): Path {
    val data = Path.of(context.dataRoot)
    val root = (if (create) Files.createDirectories(data) else data).toRealPath()
    val directory = root.resolve(GalDownloadDirectory)
    if (create) Files.createDirectories(directory)
    check(!Files.isSymbolicLink(directory)) { "游戏包下载目录不能指向其他位置。" }
    val resolved = directory.toRealPath()
    check(resolved == directory && Files.isDirectory(resolved, NOFOLLOW_LINKS)) { "游戏包下载目录不可用。" }
    return resolved
}

internal fun readableGalPackage(context: PlatformContext, file: GalDownloadedFile): Path? = runCatching {
    if (!galPlatformAvailable || file.nativeId != null) return null
    val uri = URI(file.location)
    if (uri.scheme != "file" || uri.isOpaque || uri.query != null || uri.fragment != null) return null
    val candidate = Path.of(uri)
    val directory = galPackageDirectory(context, create = false)
    if (candidate.parent != directory || candidate.fileName.toString() != file.fileName ||
        !Files.isRegularFile(candidate, NOFOLLOW_LINKS)) return null
    candidate.toRealPath().takeIf { it.parent == directory && Files.isReadable(it) }
}.getOrNull()

private fun galWindowsFilename(value: String): String {
    val normalized = value.trim().map { ch -> if (ch.isISOControl() || ch in "<>:\"/\\|?*") '_' else ch }
        .joinToString("").trim('.', ' ')
    require(normalized.isNotEmpty()) { "来源没有提供可用的包文件名。" }
    val extension = normalized.substringAfterLast('.', "").takeIf { it.length in 1..16 }?.let { ".$it" }.orEmpty()
    val stem = normalized.removeSuffix(extension).take(125).trimEnd('.', ' ')
    val name = if (GalReservedFilename.matches(stem.substringBefore('.').trimEnd())) "_$stem" else stem
    return name + extension
}

private fun publishGalPackage(temporary: Path, directory: Path, filename: String): Path {
    val suffix = filename.substringAfterLast('.', "").takeIf { it.length in 1..16 }?.let { ".$it" }.orEmpty()
    val stem = filename.removeSuffix(suffix)
    for (number in 1..1_000) {
        val name = if (number == 1) filename else "$stem ($number)$suffix"
        val candidate = directory.resolve(name)
        try {
            return Files.move(temporary, candidate)
        } catch (_: FileAlreadyExistsException) {
            // Never replace an existing game package; another user download can own it.
        }
    }
    error("下载目录中的同名文件过多，请先整理目录。")
}
