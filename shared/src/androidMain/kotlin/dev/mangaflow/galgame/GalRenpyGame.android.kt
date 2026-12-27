package dev.mangaflow.galgame

import android.content.Intent
import android.webkit.WebView
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal const val GAL_RENPY_VERSION = "renpyVersion"
internal const val GAL_RENPY_FOLDER = "renpyFolder"
internal const val GAL_RENPY_GAME = "renpyGame"
internal const val GAL_RENPY_TITLE = "renpyTitle"
private const val MIB = 1024L * 1024L
private const val MAX_CONTENT = 256L * MIB
private const val MAX_ENGINE = 100L * MIB
private const val MAX_ENTRIES = 24000

private val scriptVersion = Regex("""^\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,?\s*\)$""")
private val vcVersion = Regex("""(?m)^version\s*=\s*["'](\d+\.\d+\.\d+)(?:\.\d+)?["']\s*$""")
private val unofficial = Regex("""(?m)^(?:nightly\s*=\s*True|official\s*=\s*False)\s*$""")
private val nativeSuffixes = setOf("dll", "pyd", "so", "dylib", "node", "exe")
private val skipDirs = setOf("saves", "__pycache__", ".git")
private val scriptExtensions = setOf("rpy", "rpyc")
private val versionedSo = Regex("""\.so\.\d""")

internal data class GalRenpyGame(
    val release: GalRenpyRelease,
    val files: AndroidGalGameFiles,
    val gamePath: String,
    val content: List<AndroidGalGameEntry>,
)

internal data class GalRenpyPayload(val archive: File, val fingerprint: String)
internal data class GalRenpyCore(val release: GalRenpyRelease, val web: File, val sdk: File)

private fun pathUnder(parent: String, name: String): String = if (parent.isEmpty()) name else "$parent/$name"
private fun gameFilePath(root: String, path: String) = if (root.isEmpty()) path else path.removePrefix("$root/")
private fun safeEntry(name: String) = name.isNotEmpty() && name.length <= 255 && name != "." && name != ".." &&
    name.none { it == '/' || it == '\\' || it == ':' || it.code < 32 || it.code == 127 }

private fun AndroidGalGameFiles.readMarker(entry: AndroidGalGameEntry): String {
    require(!entry.directory && (entry.length ?: 0L) <= 8192) { "作品版本标记无效。" }
    return open(entry).buffered().use { stream ->
        val buffer = ByteArray(8193)
        var size = 0
        while (size < buffer.size) {
            val read = stream.read(buffer, size, buffer.size - size)
            if (read <= 0) break
            size += read
        }
        require(size < buffer.size) { "作品版本标记过长。" }
        buffer.decodeToString(0, size).removePrefix("\uFEFF").trim()
    }
}

private suspend fun inspectRenpyGame(context: PlatformContext, folder: String): GalRenpyGame {
    val files = androidGalGameFiles(context, folder)
    suspend fun candidate(base: String, gameDir: String): GalRenpyGame? {
        val script = files.resolve(pathUnder(gameDir, "script_version.txt"))
        val vc = files.resolve(pathUnder(base, "renpy/vc_version.py"))
        val scriptText = script?.let { files.readMarker(it) }
        val scriptNumber = scriptText?.let { scriptVersion.matchEntire(it)?.groupValues?.drop(1)?.joinToString(".") }
        if (scriptText != null && scriptNumber == null) return null
        val engineText = vc?.let { files.readMarker(it) }
        if (engineText != null && unofficial.containsMatchIn(engineText)) return null
        val engineNumber = engineText?.let { vcVersion.find(it)?.groupValues?.get(1) }
        if (engineNumber != null && scriptNumber != null && engineNumber != scriptNumber) return null
        val version = engineNumber ?: scriptNumber ?: return null
        val release = galRenpyReleases[version] ?: return null

        val children = mutableListOf<AndroidGalGameEntry>()
        var knownSize = 0L
        var entries = 0
        var hasScript = false
        suspend fun scan(dir: String, depth: Int) {
            require(depth <= 32) { "游戏目录的嵌套过深。" }
            val listed = files.children(dir)
            entries += listed.size
            require(entries <= MAX_ENTRIES) { "游戏超过网页核心的文件数上限。" }
            val names = mutableSetOf<String>()
            for (entry in listed) {
                currentCoroutineContext().ensureActive()
                require(safeEntry(entry.name) && entry.path == pathUnder(dir, entry.name) && names.add(entry.name)) {
                    "游戏目录中有无法安全定位的条目。"
                }
                val name = entry.name.lowercase()
                val path = gameFilePath(gameDir, entry.path)
                if (entry.directory) {
                    if (name !in skipDirs && !name.startsWith('.')) scan(entry.path, depth + 1)
                    continue
                }
                val extension = name.substringAfterLast('.', "")
                if (name.startsWith('.') || extension in setOf("bak", "rpyb", "save")) continue
                require(extension !in nativeSuffixes && !versionedSo.containsMatchIn(name) &&
                    (extension != "whl" || name.endsWith("-none-any.whl"))) {
                    "游戏包含需要桌面原生模块的文件：${path.take(90)}。"
                }
                if (extension in setOf("pyc", "pyo")) {
                    val source = pathUnder(dir, entry.name.dropLast(1))
                    require(files.resolve(source)?.directory == false) { "游戏含有只提供桌面 Python 字节码的模块。" }
                    continue
                }
                if (path.equals("renpyweb_remote_files.txt", ignoreCase = true)) {
                    require(files.readMarker(entry).isBlank()) { "作品含有需要联网下载的分段网页资源。" }
                    continue
                }
                knownSize += (entry.length ?: 0L).coerceAtLeast(0L)
                require(knownSize <= MAX_CONTENT) { "当前内置网页核心每部最多载入 256 MiB 游戏数据。" }
                if (extension in scriptExtensions) hasScript = true
                if (extension == "rpa" && inspectGalRenpyArchive(files.open(entry))) hasScript = true
                children += entry
            }
        }
        scan(gameDir, 0)
        if (!hasScript) return null
        return GalRenpyGame(release, files, gameDir, children.sortedBy { it.path })
    }

    val top = files.children()
    val direct = top.firstOrNull { it.directory && it.name == "game" }
    if (direct != null) return candidate("", direct.path) ?: error("这部游戏的 Ren’Py 精确版本不在已核验的官方发行物中。")
    if (top.any { !it.directory && it.name == "script_version.txt" }) {
        return candidate("", "") ?: error("无法为该游戏内容匹配官方 Ren’Py 版本。")
    }
    val roots = top.filter { it.directory && safeEntry(it.name) && !it.name.startsWith('.') }.take(33)
    require(roots.size <= 32) { "请选择具体作品的目录。" }
    val candidates = roots.mapNotNull { wrapper ->
        files.resolve(pathUnder(wrapper.path, "game"))?.takeIf { it.directory }?.let { wrapper.path to it.path }
    }
    val (base, game) = candidates.singleOrNull() ?: error("请选择仅包含一部 Ren’Py 作品的目录或该作品的 game 目录。")
    return candidate(base, game) ?: error("未能从作品文件确认已登记的 Ren’Py 精确版本。")
}

internal suspend fun inspectGalRenpyEdition(context: PlatformContext, folder: GalFolder): String? =
    withContext(Dispatchers.IO) {
        try { inspectRenpyGame(context, folder.uri).release.version } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
    }

internal suspend fun recheckGalRenpyGame(context: PlatformContext, folder: String, release: GalRenpyRelease): GalRenpyGame =
    withContext(Dispatchers.IO) {
        inspectRenpyGame(context, folder).also { require(it.release == release) { "作品目录已变化，请重新识别后再运行。" } }
    }

internal fun openGalRenpySetup(context: PlatformContext, version: String): Boolean {
    if (version !in galRenpyReleases) return false
    return startRunner(context, Intent(context, GalRenpyActivity::class.java).putExtra(GAL_RENPY_VERSION, version))
}

internal suspend fun launchGalRenpy(
    context: PlatformContext, game: GalGame, request: GalLaunchRequest,
): GalLaunchResult {
    val version = game.androidEdition?.renpyVersion
    val folder = game.folderUri
    if (version == null || version !in galRenpyReleases || folder.isNullOrBlank()) return GalLaunchResult(
        GalLaunchStatus.INVALID_ENTRY, "请选择可匹配官方 Ren’Py 版本的游戏目录。")
    if (WebView.getCurrentWebViewPackage() == null) return GalLaunchResult(
        GalLaunchStatus.RUNNER_MISSING, "请启用 Android System WebView 后再运行。")
    return request.dispatch {
        val opened = startRunner(context, Intent(context, GalRenpyActivity::class.java)
            .putExtra(GAL_RENPY_VERSION, version).putExtra(GAL_RENPY_FOLDER, folder)
            .putExtra(GAL_RENPY_GAME, game.id).putExtra(GAL_RENPY_TITLE, game.title.take(150)))
        if (opened) GalLaunchResult(GalLaunchStatus.OPENING, "正在应用内准备 Ren’Py $version。")
        else GalLaunchResult(GalLaunchStatus.FAILED, "无法打开内置 Ren’Py 播放器。")
    }
}

internal suspend fun prepareGalRenpyCore(context: PlatformContext, release: GalRenpyRelease,
    progress: (String, Float?) -> Unit): GalRenpyCore = withContext(Dispatchers.IO) {
    val web = verifiedGalUpstreamArchive(context, release.url("web"), release.webSha256, GAL_RENPY_WEB_LIMIT) {
        progress("准备 Ren’Py ${release.version} 网页运行时", it)
    }
    val sdk = verifiedGalUpstreamArchive(context, release.url("sdk"), release.sdkSha256, GAL_RENPY_SDK_LIMIT) {
        progress("准备同版 Python 脚本与引擎资源", it)
    }
    GalRenpyCore(release, web, sdk)
}

internal suspend fun prepareGalRenpyGame(context: PlatformContext, game: GalRenpyGame, core: GalRenpyCore): GalRenpyPayload {
    var staging: File? = null
    try {
        return withContext(Dispatchers.IO) {
            require(game.release == core.release) { "作品目录已变化，请重新识别后再运行。" }
            val output = File.createTempFile("gal-renpy-", ".zip", context.cacheDir)
            staging = output
            val fingerprint = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            ZipOutputStream(output.outputStream().buffered()).use { zip ->
                zip.setLevel(1)
                suspend fun add(path: String, input: InputStream, limit: Long, digest: MessageDigest? = null): Long {
                    input.use {
                        zip.putNextEntry(ZipEntry(path))
                        var received = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = it.read(buffer)
                            if (count < 0) break
                            received += count
                            require(received <= limit) { "游戏或运行时超出了网页核心的内存预算。" }
                            zip.write(buffer, 0, count)
                            digest?.update(buffer, 0, count)
                        }
                        zip.closeEntry()
                        return received
                    }
                }
                ZipFile(core.sdk).use { sdk ->
                    val prefix = "renpy-${core.release.version}-sdk/"
                    val boot = sdk.getEntry(prefix + "renpy.py") ?: error("官方 SDK 缺少启动脚本。")
                    require(sdk.getEntry(prefix + "renpy/__init__.py") != null) { "官方 SDK 缺少 Ren’Py 模块。" }
                    var engineBytes = add("main.py", sdk.getInputStream(boot), MAX_ENGINE)
                    engineBytes += add("renpy.py", sdk.getInputStream(boot), MAX_ENGINE - engineBytes)
                    for (entry in sdk.entries().asSequence()) {
                        if (entry.isDirectory || !entry.name.startsWith(prefix + "renpy/")) continue
                        val path = entry.name.removePrefix(prefix)
                        if (path.split('/').any { !safeEntry(it) || it == "__pycache__" }) continue
                        val extension = path.substringAfterLast('.', "").lowercase()
                        if (extension in nativeSuffixes || extension in setOf("pyc", "pyo", "pyx", "pxd", "pxi")) continue
                        engineBytes += add(path, sdk.getInputStream(entry), MAX_ENGINE - engineBytes)
                    }
                }
                var gameBytes = 0L
                val fileHash = MessageDigest.getInstance("SHA-256")
                for (entry in game.content) {
                    val path = "game/" + gameFilePath(game.gamePath, entry.path)
                    val copied = add(path, game.files.open(entry), MAX_CONTENT - gameBytes, fileHash)
                    require(entry.length == null || entry.length == copied) { "游戏文件在载入时发生变化，请重试。" }
                    gameBytes += copied
                    fingerprint.update(path.toByteArray(Charsets.UTF_8))
                    fingerprint.update(0)
                    fingerprint.update(fileHash.digest())
                }
            }
            // The provider may have replaced a file during the first core download. Inspect the
            // finished, private snapshot before the WebView can execute it.
            ZipFile(output).use { staged ->
                staged.getEntry("game/script_version.txt")?.let { marker ->
                    require(marker.size in 1L..8192L) { "作品的版本标记已变化。" }
                    val raw = staged.getInputStream(marker).bufferedReader().use { it.readText() }.trim().removePrefix("\uFEFF")
                    val version = scriptVersion.matchEntire(raw)?.groupValues?.drop(1)?.joinToString(".")
                    require(version == core.release.version) { "作品的版本标记已变化。" }
                }
                var hasStory = false
                for (entry in staged.entries().asSequence().filter { it.name.startsWith("game/") }) {
                    currentCoroutineContext().ensureActive()
                    when (entry.name.substringAfterLast('.', "").lowercase()) {
                        "rpy", "rpyc" -> hasStory = true
                        "rpa" -> if (inspectGalRenpyArchive(staged.getInputStream(entry))) hasStory = true
                    }
                }
                require(hasStory) { "作品目录中的脚本已变化。" }
            }
            currentCoroutineContext().ensureActive()
            val id = fingerprint.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            GalRenpyPayload(output, id)
        }
    } catch (failure: Throwable) {
        staging?.delete()
        throw failure
    }
}
