package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.openPlatformUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.io.IOException
import java.net.URI
import java.nio.file.DirectoryIteratorException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal actual val galPlatformAvailable: Boolean =
    System.getProperty("os.name", "").startsWith("Windows", ignoreCase = true)

internal actual fun galPlatformRunners(): List<GalRunner> =
    if (galPlatformAvailable) listOf(GalRunner.WINDOWS, GalRunner.WINDOWS_JAPANESE, GalRunner.STEAM) else emptyList()

internal actual suspend fun inspectGalFolder(context: PlatformContext, uri: String): GalFolder =
    withContext(Dispatchers.IO) {
        check(galPlatformAvailable) { "当前桌面系统暂不支持 Galgame" }
        val root = localFolder(uri) ?: throw IllegalArgumentException("无法访问游戏文件夹，请重新选择")
        val paths = try {
            scanGalFolder(root)
        } catch (failure: IOException) {
            throw IllegalArgumentException("无法读取游戏文件夹，请重新选择", failure)
        } catch (failure: SecurityException) {
            throw IllegalArgumentException("文件夹读取权限不足，请重新选择", failure)
        }
        val title = root.fileName?.toString()?.takeIf { it.isNotBlank() } ?: "未命名游戏"
        val executablePaths = paths.filter { it.endsWith(".exe", ignoreCase = true) }
        GalFolder(
            uri = root.toUri().toString(),
            title = title,
            engine = detectGalEngine(paths),
            executables = rankGalExecutables(executablePaths, title),
            cover = namedArtwork(root, paths, listOf("cover", "poster", "folder", "boxart", "keyart", "封面")),
            artwork = namedArtwork(root, paths, listOf("banner", "artwork", "background", "backdrop", "hero", "横幅", "背景")),
        )
    }

internal actual suspend fun inspectGalBatch(context: PlatformContext, rootUri: String): List<GalFolder> =
    withContext(Dispatchers.IO) {
        check(galPlatformAvailable) { "当前桌面系统暂不支持 Galgame 批量导入。" }
        val root = localFolder(rootUri) ?: throw IllegalArgumentException("无法访问游戏总目录，请重新选择。")
        val candidates = try {
            Files.newDirectoryStream(root).use { directories ->
                directories.asSequence().take(256).mapNotNull { entry ->
                    if (!Files.isDirectory(entry, NOFOLLOW_LINKS)) return@mapNotNull null
                    val real = runCatching { entry.toRealPath() }.getOrNull() ?: return@mapNotNull null
                    real.takeIf { it == entry && it.parent == root }
                }.sortedBy { it.fileName.toString().lowercase() }.take(64).toList()
            }
        } catch (failure: IOException) {
            throw IllegalArgumentException("无法读取游戏总目录。", failure)
        } catch (failure: DirectoryIteratorException) {
            throw IllegalArgumentException("游戏总目录读取中断，请重新选择。", failure)
        } catch (failure: SecurityException) {
            throw IllegalArgumentException("游戏总目录读取权限不足。", failure)
        }
        val games = mutableListOf<GalFolder>()
        for (candidate in candidates) {
            currentCoroutineContext().ensureActive()
            // One unreadable game folder must not discard other usable folders.
            val folder = try { inspectGalFolder(context, candidate.toUri().toString()) }
                catch (_: IllegalArgumentException) { continue }
            if (folder.executables.isNotEmpty() || folder.engine != GalEngine.UNKNOWN) games += folder
        }
        games
    }

internal actual suspend fun launchGalGame(
    context: PlatformContext,
    game: GalGame,
    runner: GalRunner,
): GalLaunchResult = withContext(Dispatchers.IO) {
    if (!galPlatformAvailable) {
        return@withContext GalLaunchResult(GalLaunchStatus.FAILED, "当前桌面系统暂不支持 Galgame")
    }
    when (runner) {
        GalRunner.AUTO -> if (game.folderUri == null && game.steamId != null) launchSteamGame(game.steamId)
            else launchWindowsGame(game)
        GalRunner.WINDOWS -> launchWindowsGame(game)
        GalRunner.WINDOWS_JAPANESE -> launchWindowsGame(game, japaneseLocale = true)
        GalRunner.STEAM -> launchSteamGame(game.steamId)
        GalRunner.ENGINEHOST, GalRunner.WINLATOR, GalRunner.KIRIKIRI_WEB, GalRunner.ANDROID_APP, GalRunner.PPSSPP ->
            GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请为此作品选择 Windows 本地、日语转区或 Steam 启动方式")
    }
}

internal actual fun openGalRunnerSetup(context: PlatformContext, game: GalGame, runner: GalRunner): Boolean =
    galPlatformAvailable && when (runner) {
        GalRunner.WINDOWS_JAPANESE -> openGalJapaneseLocaleSetup(context, game)
        GalRunner.STEAM -> openPlatformUrl(context, SteamSetupUrl)
        else -> false
    }

private const val SteamSetupUrl = "https://store.steampowered.com/about/"
private const val ScanDepth = 3
private const val ScanEntryLimit = 4_096
private val ArtworkExtensions = setOf("png", "jpg", "jpeg", "webp")

private fun localFolder(value: String?): Path? {
    val uri = value?.let { runCatching { URI(it) }.getOrNull() } ?: return null
    if (!uri.scheme.equals("file", ignoreCase = true) || uri.isOpaque || uri.query != null || uri.fragment != null) {
        return null
    }
    return runCatching { Path.of(uri).toRealPath() }.getOrNull()?.takeIf { Files.isDirectory(it) }
}

private suspend fun scanGalFolder(root: Path): List<String> {
    val pending = ArrayDeque<Pair<Path, Int>>()
    val seenDirectories = hashSetOf(root)
    val paths = mutableListOf<String>()
    var inspected = 0
    pending.addLast(root to 0)

    while (pending.isNotEmpty() && inspected < ScanEntryLimit) {
        currentCoroutineContext().ensureActive()
        val (directory, depth) = pending.removeFirst()
        try {
            Files.newDirectoryStream(directory).use { entries ->
                for (entry in entries) {
                    if (inspected++ >= ScanEntryLimit) break
                    if (Files.isDirectory(entry, NOFOLLOW_LINKS)) {
                        // Resolve Windows junctions before opening any child directory stream.
                        val real = runCatching { entry.toRealPath() }.getOrNull() ?: continue
                        if (!real.startsWith(root) || !seenDirectories.add(real)) continue
                        paths += relativeName(root, real) + "/"
                        if (depth < ScanDepth) pending.addLast(real to depth + 1)
                    } else if (Files.isRegularFile(entry, NOFOLLOW_LINKS)) {
                        paths += relativeName(root, entry)
                    }
                }
            }
        } catch (failure: IOException) {
            if (directory == root) throw failure
        } catch (failure: DirectoryIteratorException) {
            if (directory == root) throw IOException(failure)
        } catch (failure: SecurityException) {
            if (directory == root) throw failure
        }
    }
    return paths
}

private fun relativeName(root: Path, entry: Path): String =
    root.relativize(entry).joinToString("/")

private fun namedArtwork(root: Path, paths: List<String>, names: List<String>): String? =
    paths.asSequence()
        .filter { path ->
            val file = path.substringAfterLast('/').lowercase()
            file.substringBeforeLast('.') in names && file.substringAfterLast('.', "") in ArtworkExtensions
        }
        .sortedWith(compareBy<String> { path -> path.count { it == '/' } }.thenBy { path ->
            names.indexOf(path.substringAfterLast('/').substringBeforeLast('.').lowercase())
        }.thenBy { it })
        .firstNotNullOfOrNull { regularChild(root, it)?.toUri()?.toString() }

private fun regularChild(root: Path, relative: String): Path? = runCatching {
    val path = Path.of(relative)
    if (path.root != null || path.any { it.toString() in setOf(".", "..") }) return null
    var current = root
    for (part in path) {
        current = current.resolve(part).toRealPath()
        if (!current.startsWith(root)) return null
    }
    current.takeIf { it != root && Files.isRegularFile(it) && Files.isReadable(it) }
}.getOrNull()

private fun launchWindowsGame(game: GalGame, japaneseLocale: Boolean = false): GalLaunchResult {
    val root = localFolder(game.folderUri)
        ?: return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "游戏文件夹已移动或不可访问，请重新选择")
    val relative = galRelativePath(game.executable)?.takeIf { it.endsWith(".exe", ignoreCase = true) }
        ?: return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请在作品详情里选择游戏的 EXE")
    val executable = regularChild(root, relative)?.takeIf { it.fileName.toString().endsWith(".exe", ignoreCase = true) }
        ?: return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "找不到游戏文件夹内的 EXE，请重新选择启动文件")
    if (japaneseLocale) return launchJapaneseGalGame(game, executable)
    return try {
        val process = ProcessBuilder(executable.toString())
            .directory(executable.parent.toFile())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        GalLaunchResult(GalLaunchStatus.STARTED, "Windows 已启动游戏进程", session = desktopGalRunningSession(process))
    } catch (_: IOException) {
        GalLaunchResult(GalLaunchStatus.FAILED, "Windows 无法启动这个 EXE。请检查可执行文件和游戏依赖")
    } catch (_: SecurityException) {
        GalLaunchResult(GalLaunchStatus.FAILED, "Windows 未授予启动权限，请检查文件权限")
    }
}

private fun launchSteamGame(appId: Int?): GalLaunchResult {
    if (appId == null || appId <= 0) {
        return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请在作品详情里填写有效的 Steam App ID")
    }
    val dispatched = runCatching {
        val desktop = Desktop.getDesktop()
        if (!desktop.isSupported(Desktop.Action.BROWSE)) return@runCatching false
        desktop.browse(URI("steam://rungameid/$appId"))
        true
    }.getOrDefault(false)
    return if (dispatched) {
        GalLaunchResult(GalLaunchStatus.HANDED_OFF, "已向 Windows 提交 Steam 启动请求")
    } else {
        GalLaunchResult(GalLaunchStatus.SETUP_REQUIRED, "无法打开 Steam，请先安装客户端并确认 steam:// 协议可用")
    }
}

internal actual fun retainGalArtwork(context: PlatformContext, uri: String) {
    dev.mangaflow.storage.retainDocumentPermission(context, uri)
}
