package dev.mangaflow.update

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.openDownloadConnection
import dev.mangaflow.platform.storage.cacheDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.update4j.Configuration
import org.update4j.FileMetadata
import org.update4j.UpdateOptions
import org.update4j.service.UpdateHandler
import java.io.File
import java.io.InputStream
import java.io.IOException
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

/** The application supplies its normal save-and-close action; updates never kill an unsaved JVM. */
object DesktopUpdateExit {
    @Volatile var requestExit: (() -> Unit)? = null
}

private data class UpdateFile(val path: String, val bytes: Long, val sha256: String, val checksum: String, val url: String)
private data class DesktopPlan(
    val root: File, val work: File, val version: String, val protocol: Int,
    val files: List<UpdateFile>, val changed: List<UpdateFile>,
) : NativeIncrementalFiles
private val hashPattern = Regex("[a-f0-9]{64}")
private const val RELEASE_PREFIX = "https://github.com/wozhenbang2004/MangaFlow/releases/download/"
private const val MAX_FILE_BYTES = 2L * 1024 * 1024 * 1024

internal actual suspend fun planNativeIncrementalUpdate(
    context: PlatformContext, release: AppRelease, releaseMetadata: String, route: DownloadRouteSnapshot,
): NativeIncrementalPlan? = withContext(Dispatchers.IO) {
    val executable = System.getProperty("jpackage.app-path")?.let(::File)
        ?: ProcessHandle.current().info().command().orElse(null)?.let(::File)
        ?: return@withContext null
    if (!executable.name.equals("MangaFlow.exe", true)) return@withContext null
    val root = executable.canonicalFile.parentFile
    if (!File(root, "app/MangaFlow.cfg").isFile || !File(root, "runtime").isDirectory) return@withContext null
    val metadata = JSONObject(releaseMetadata)
    val assets = metadata.optJSONArray("assets") ?: return@withContext null
    val available = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
    val prefix = "MangaFlow-" + release.versionName + "-windows-x64"
    val asset = listOf("$prefix.update-v2.json", "$prefix.update.json")
        .firstNotNullOfOrNull { name -> available.firstOrNull { it.optString("name") == name } }
        ?: return@withContext null
    val digest = asset.optString("digest").removePrefix("sha256:").lowercase()
    require(hashPattern.matches(digest)) { "增量清单缺少发布摘要" }
    val bytes = asset.optLong("size")
    require(bytes in 1..(2L * 1024 * 1024)) { "增量清单大小无效" }
    val manifestUrl = asset.optString("browser_download_url")
    require(manifestUrl == "${RELEASE_PREFIX}v${release.versionName}/${asset.optString("name")}") {
        "增量清单地址与发布版本不符"
    }
    val data = readOfficial(manifestUrl, bytes, route)
    require(hash(data) == digest) { "增量清单校验失败" }
    val manifest = JSONObject(data.toString(Charsets.UTF_8))
    val protocol = manifest.optInt("protocol")
    if (protocol !in 1..2 || manifest.optString("version") != release.versionName) return@withContext null
    if (release.sourceCommit.isNotBlank() && manifest.optString("sourceCommit") != release.sourceCommit)
        return@withContext null
    // Existing v1 clients remain app-only and require the identical native runtime.
    // Protocol v2 includes runtime files and the launcher, so release gaps are safe.
    if (protocol == 1 && manifest.optString("runtimeFingerprint") != runtimeFingerprint(File(root, "runtime")))
        return@withContext null
    val entries = manifest.getJSONArray("files")
    require(entries.length() in 1..4000) { "增量文件清单无效" }
    val files = (0 until entries.length()).map { index ->
        val entry = entries.getJSONObject(index)
        val path = entry.getString("path")
        safeInstallFile(root, path)
        val fileHash = entry.getString("sha256")
        val fileBytes = entry.getLong("size")
        val checksum = entry.getString("checksum")
        val url = entry.getString("url")
        require(hashPattern.matches(fileHash) && fileBytes in 0..MAX_FILE_BYTES &&
            Regex("[a-f0-9]{1,8}").matches(checksum)) { "增量文件信息无效" }
        require(url.startsWith(RELEASE_PREFIX)) { "增量文件不属于当前项目发布" }
        require(URI(url).host == "github.com" && URI(url).scheme == "https") { "增量文件地址无效" }
        UpdateFile(path, fileBytes, fileHash, checksum, url)
    }
    require(files.map { it.path.lowercase() }.toSet().size == files.size) { "增量文件路径重复" }
    require(files.any { it.path == "app/MangaFlow.cfg" }) { "增量清单缺少启动配置" }
    if (protocol == 2) {
        require(files.any { it.path == "MangaFlow.exe" } && files.any { it.path.startsWith("runtime/") }) {
            "完整增量清单缺少启动器或 Java 运行时"
        }
    }
    val changed = files.filter { entry ->
        currentCoroutineContext().ensureActive()
        val local = safeInstallFile(root, entry.path)
        !local.isFile || local.length() != entry.bytes || hash(local) != entry.sha256
    }
    val total = changed.sumOf { it.bytes }
    if (total <= 0L || total >= release.bytes) return@withContext null
    val work = File(cacheDirectory(context).path, "updates/incremental/" + digest)
    check(work.isDirectory || work.mkdirs()) { "无法创建增量更新目录" }
    val plan = DesktopPlan(root, work, release.versionName, protocol, files, changed)
    // Bind the file list to this offer, not a process-wide map of every past release.
    // A restart freshly validates both the release manifest and the staged payload.
    val payload = File(work, "payload")
    val ready = if (payload.isDirectory) changed.sumOf { entry ->
        currentCoroutineContext().ensureActive()
        if (stagedFileMatches(payload, entry)) entry.bytes else 0L
    } else 0L
    NativeIncrementalPlan(plan, total, ready)
}

private fun stagedFileMatches(payload: File, entry: UpdateFile): Boolean {
    val file = safeInstallFile(payload, entry.path)
    return file.isFile && file.length() == entry.bytes && hash(file) == entry.sha256
}

internal actual suspend fun downloadNativeIncrementalUpdate(
    context: PlatformContext, plan: NativeIncrementalPlan, route: DownloadRouteSnapshot, onProgress: (Long, Long) -> Unit,
) = withContext(Dispatchers.IO) {
    val state = plan.files as? DesktopPlan ?: error("增量计划已失效，请重新检查更新")
    val cancellation = currentCoroutineContext()
    val payload = File(state.work, "payload")
    check(payload.isDirectory || payload.mkdirs()) { "无法创建增量暂存目录" }
    // A previously verified whole file can be reused after a canceled download.
    // Partial bytes are never trusted, and the plan is keyed by the immutable manifest digest.
    val missing = state.changed.filter { entry ->
        cancellation.ensureActive()
        !stagedFileMatches(payload, entry)
    }
    val remainingBytes = missing.sumOf { it.bytes }
    val retainedBytes = plan.bytes - remainingBytes
    onProgress(retainedBytes, plan.bytes)
    val archive = File(state.work, "download.zip")
    if (missing.isNotEmpty()) {
        val xml = buildString {
            append("<configuration><base path=\"").append(escapeXml(payload.canonicalPath)).append("\"/><files>")
            missing.forEach { entry ->
                append("<file path=\"").append(escapeXml(entry.path)).append("\" uri=\"")
                    .append(escapeXml(entry.url)).append("\" size=\"").append(entry.bytes)
                    .append("\" checksum=\"").append(entry.checksum).append("\"/>")
            }
            append("</files></configuration>")
        }
        val config = Configuration.read(StringReader(xml))
        val byPath = missing.associateBy { safeInstallFile(payload, it.path).toPath().toAbsolutePath().normalize() }
        val result = config.update(UpdateOptions.archive(archive.toPath()).updateHandler(object : UpdateHandler {
            override fun openDownloadStream(file: FileMetadata): InputStream {
                cancellation.ensureActive()
                val entry = byPath[file.path.toAbsolutePath().normalize()] ?: error("未知增量文件")
                val connection = officialConnection(entry.url, route, entry.bytes)
                val input = try { connection.inputStream }
                    catch (failure: Exception) { connection.disconnect(); throw failure }
                // A chunked response may omit Content-Length. Bound every read before
                // update4j writes the bytes and keep its post-download SHA check as well.
                return object : InputStream() {
                    private var left = entry.bytes
                    private val single = ByteArray(1)
                    override fun read(): Int = if (read(single, 0, 1) == -1) -1 else single[0].toInt() and 255
                    override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                        cancellation.ensureActive()
                        java.util.Objects.checkFromIndexSize(off, len, buffer.size)
                        if (len == 0) return 0
                        val n = input.read(buffer, off, minOf(left + 1L, len.toLong()).toInt())
                        if (n < 0 && left != 0L) throw IOException("增量文件未下载完整")
                        if (n > left) throw IOException("增量文件超出发布大小")
                        if (n > 0) left -= n
                        return n
                    }
                    override fun close() {
                        try { input.close() } finally { connection.disconnect() }
                    }
                }
            }
            override fun updateDownloadProgress(frac: Float) {
                cancellation.ensureActive()
                onProgress(retainedBytes + (remainingBytes * frac.coerceIn(0f, 1f)).toLong(), plan.bytes)
            }
            override fun validatingFile(file: FileMetadata, path: Path) {
                cancellation.ensureActive()
                val entry = byPath[file.path.toAbsolutePath().normalize()] ?: error("未知增量文件")
                require(Files.size(path) == entry.bytes && hash(path) == entry.sha256) { "增量文件 SHA-256 校验失败" }
            }
            override fun doneDownloadFile(file: FileMetadata, path: Path) {
                cancellation.ensureActive()
                val destination = file.path
                Files.createDirectories(destination.parent)
                Files.copy(path, destination, StandardCopyOption.REPLACE_EXISTING)
            }
        }))
        result.exception?.let { failure ->
            cancellation.ensureActive()
            // The update library may wrap network and disk errors. Neither is
            // grounds for starting a much larger installer over the same route.
            val causes = generateSequence<Throwable>(failure) { it.cause }.take(8).toList()
            causes.filterIsInstance<NativeTransferInterrupted>().firstOrNull()?.let { throw it }
            if (causes.any { it is IOException })
                throw NativeTransferInterrupted("增量传输中断，请检查网络和存储空间，已核对的文件可复用", failure)
            throw failure
        }
    }
    state.changed.forEach { entry ->
        cancellation.ensureActive()
        require(stagedFileMatches(payload, entry)) { "增量暂存不完整，请重新下载" }
    }
    archive.delete()
    onProgress(plan.bytes, plan.bytes)
}

internal actual fun installNativeIncrementalUpdate(context: PlatformContext, plan: NativeIncrementalPlan): Boolean {
    val state = plan.files as? DesktopPlan ?: return false
    val payload = File(state.work, "payload")
    // Construct the handoff from the selected manifest in memory, including after restart.
    // A cleaned or modified payload must be caught before asking the app to close.
    require(state.changed.all { stagedFileMatches(payload, it) }) { "增量暂存不完整，请重新下载" }
    val install = JSONObject().put("Mode", "incremental").put("InstallRoot", state.root.canonicalPath)
        .put("TargetVersion", state.version).put("Protocol", state.protocol).put("PayloadRoot", payload.canonicalPath)
        .put("Files", JSONArray(state.files.map { JSONObject().put("Path", it.path).put("Size", it.bytes).put("Sha256", it.sha256) }))
        .put("ChangedPaths", JSONArray(state.changed.map { it.path }))
        .put("LocalAppData", desktopLauncherLocalAppData())
        .put("ResultPath", File(cacheDirectory(context).path, "updates/last-result.json").canonicalPath)
    return launchDesktopHandoff(state.work, install.toString())
}

internal fun launchNativeInstaller(context: PlatformContext, path: String): Boolean {
    val installer = File(path).canonicalFile
    require(installer.isFile && installer.extension.lowercase() in setOf("msi", "exe"))
    val work = File(cacheDirectory(context).path, "updates/installer-handoff")
    check(work.isDirectory || work.mkdirs())
    val executable = System.getProperty("jpackage.app-path")?.let(::File)
        ?: ProcessHandle.current().info().command().orElse(null)?.let(::File)
    val plan = JSONObject().put("Mode", "installer").put("Installer", installer.path)
        .put("InstallerSize", installer.length()).put("InstallerSha256", hash(installer))
        .put("InstallRoot", executable?.canonicalFile?.parentFile?.path.orEmpty())
        .put("LocalAppData", desktopLauncherLocalAppData())
        .put("ResultPath", File(cacheDirectory(context).path, "updates/last-result.json").canonicalPath)
    return launchDesktopHandoff(work, plan.toString())
}

private fun desktopLauncherLocalAppData(): String =
    System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
        ?: File(System.getProperty("user.home"), "AppData/Local").absolutePath

private fun launchDesktopHandoff(work: File, plan: String): Boolean {
    val close = DesktopUpdateExit.requestExit ?: return false
    val attempt = Files.createTempDirectory(work.toPath(), "handoff-").toFile()
    val planFile = File(attempt, "install.json")
    planFile.writeText(plan, Charsets.UTF_8)
    val script = File(attempt, "install-update.ps1")
    val source = DesktopUpdateExit::class.java.getResourceAsStream("/desktop-update.ps1")
        ?: error("安装辅助程序缺失，请重新下载完整安装包")
    source.use { input -> script.outputStream().use { input.copyTo(it) } }

    val app = ProcessHandle.current()
    val appCommand = app.info().command().orElse(null)
    val launcher = app.parent().orElse(null)?.takeIf {
        appCommand != null && appCommand.equals(it.info().command().orElse(null), ignoreCase = true)
    }
    val powershell = File(System.getenv("SystemRoot"), "System32/WindowsPowerShell/v1.0/powershell.exe")
    val bootstrap = ProcessBuilder(powershell.path, "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
        "-ExecutionPolicy", "Bypass", "-File", script.canonicalPath, "-Launch",
        "-PlanPath", planFile.canonicalPath, "-ParentPid", app.pid().toString(),
        "-LauncherPid", (launcher?.pid() ?: 0L).toString())
        .redirectErrorStream(true).redirectOutput(File(attempt, "handoff.log")).start()
    try {
        if (!bootstrap.waitFor(10, TimeUnit.SECONDS) || bootstrap.exitValue() != 0) return false
    } finally {
        if (bootstrap.isAlive) bootstrap.destroyForcibly()
    }

    val ready = File(attempt, "ready")
    val errorLog = File(attempt, "handoff-error.txt")
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6)
    while (!ready.isFile) {
        if (errorLog.isFile || System.nanoTime() >= deadline) return false
        Thread.sleep(75)
    }
    File(attempt, "apply").writeText("")
    SwingUtilities.invokeLater { close() }
    return true
}

internal actual fun previousNativeUpdateResult(context: PlatformContext): String? = runCatching {
    val file = File(cacheDirectory(context).path, "updates/last-result.json")
    if (!file.isFile || file.length() > 64 * 1024) return@runCatching null
    val result = JSONObject(file.readText(Charsets.UTF_8))
    file.delete()
    result.optString("Message").takeIf { it.isNotBlank() }
}.getOrNull()

private fun safeInstallFile(root: File, path: String): File {
    require((path == "MangaFlow.exe" || path.startsWith("app/") || path.startsWith("runtime/")) &&
        path.length <= 500 && '\\' !in path &&
        path.split('/').all { it.isNotEmpty() && it != "." && it != ".." &&
            it.none { c -> c.isISOControl() || c in ":*?\\\"<>|" } }) { "增量文件路径无效" }
    val base = root.canonicalFile.toPath()
    val file = File(root, path).canonicalFile
    require(file.toPath().startsWith(base) && file.toPath() != base) { "增量文件越过安装目录" }
    return file
}
private fun runtimeFingerprint(root: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    root.walkTopDown().filter { it.isFile }.sortedBy { it.relativeTo(root).invariantSeparatorsPath }.forEach { file ->
        val line = file.relativeTo(root).invariantSeparatorsPath + "\u0000" + hash(file) + "\n"
        digest.update(line.toByteArray(Charsets.UTF_8))
    }
    return hex(digest.digest())
}
private fun hash(file: File): String = hash(file.toPath())
private fun hash(path: Path): String = Files.newInputStream(path).use { input ->
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
    hex(digest.digest())
}
private fun hash(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
private fun hex(bytes: ByteArray): String = HexFormat.of().formatHex(bytes)
private fun escapeXml(value: String): String = value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
private fun readOfficial(url: String, expectedBytes: Long, route: DownloadRouteSnapshot): ByteArray = officialConnection(url, route, expectedBytes).let { connection ->
    try {
        connection.inputStream.use { input ->
            val bytes = input.readNBytes((expectedBytes + 1).toInt())
            require(bytes.size.toLong() == expectedBytes) { "发布清单下载不完整" }
            bytes
        }
    } finally { connection.disconnect() }
}
private fun officialConnection(initial: String, route: DownloadRouteSnapshot, bytes: Long): HttpURLConnection {
    var url = URI(initial)
    repeat(6) {
        require(url.scheme == "https" && url.userInfo == null && url.port in setOf(-1, 443) && url.fragment == null &&
            url.host in setOf("github.com", "release-assets.githubusercontent.com",
            "objects.githubusercontent.com", "github-releases.githubusercontent.com")) { "增量下载地址无效" }
        val connection = route.openDownloadConnection(url.toURL())
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", "MangaFlow")
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.useCaches = false
        connection.setRequestProperty("Cache-Control", "no-cache")
        var handedOff = false
        try {
            when (val code = connection.responseCode) {
                200 -> {
                    val length = connection.getHeaderField("Content-Length")
                    if (connection.getHeaderField("Content-Range") != null ||
                        length != null && length.trim().toLongOrNull() != bytes ||
                        connection.contentEncoding?.let { !it.equals("identity", true) } == true)
                        throw NativeTransferInterrupted("增量文件响应与发布信息不符，请重新检查更新")
                    handedOff = true
                    return connection
                }
                301, 302, 303, 307, 308 -> {
                    val next = connection.getHeaderField("Location") ?: error("增量下载重定向无效")
                    url = url.resolve(next)
                }
                404, 410 -> error("增量文件已不可用（HTTP $code）")
                else -> throw NativeTransferInterrupted(updateServiceError("GitHub 增量服务", code,
                    connection.getHeaderField("Retry-After"), connection.getHeaderField("X-RateLimit-Remaining"),
                    connection.getHeaderField("X-RateLimit-Reset"), serverDate = connection.getHeaderField("Date")) +
                    "。已核对的文件可复用")
            }
        } catch (failure: IOException) {
            throw NativeTransferInterrupted("增量连接中断，请检查网络后重试", failure)
        } finally {
            if (!handedOff) connection.disconnect()
        }
    }
    error("增量下载重定向过多")
}
