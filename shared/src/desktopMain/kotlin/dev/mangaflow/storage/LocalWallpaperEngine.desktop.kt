package dev.mangaflow.storage

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val WallpaperSteamAppId = "431960"
private val WallpaperExecutableNames = listOf("wallpaper64.exe", "wallpaper32.exe")
private val WorkshopId = Regex("[0-9]{1,20}")
private val SteamLibraryPath = Regex("""(?m)^\s*"path"\s+"([^"]+)"""")
private val OldSteamLibraryPath = Regex("""(?m)^\s*"[0-9]+"\s+"((?:[a-zA-Z]:[\\/]|\\\\)[^"]+)"""")
private val SteamInstallDirectory = Regex("""(?m)^\s*"installdir"\s+"([^"]+)"""")

internal val isWindowsWallpaperEngineHost: Boolean
    get() = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

internal enum class LocalWallpaperEngineKind(val label: String, val media: WallpaperKind? = null) {
    IMAGE("图片", WallpaperKind.IMAGE), VIDEO("视频", WallpaperKind.VIDEO), SCENE("场景"), WEB("网页"),
    APPLICATION("应用"), UNKNOWN("其他");

    val canUseOnDesktop: Boolean get() = this != APPLICATION && this != UNKNOWN
}

internal data class LocalWallpaperEngineProject(
    val directory: File,
    val title: String,
    val kind: LocalWallpaperEngineKind,
    val preview: File?,
) {
    val id: String get() = directory.path
}

internal data class LocalWallpaperEngineLibrary(
    val installed: Boolean,
    val running: Boolean,
    val projects: List<LocalWallpaperEngineProject>,
)

internal suspend fun scanLocalWallpaperEngine(folderUri: String?): LocalWallpaperEngineLibrary =
    withContext(Dispatchers.IO) {
        check(isWindowsWallpaperEngineHost)
        val libraries = steamLibraries()
        val running = runningWallpaperEngine(libraries)
        val installations = wallpaperInstallations(libraries, running)
        val chosen = folderUri?.let {
            runCatching { File(URI(it)).canonicalFile }.getOrNull()?.takeIf(File::isDirectory)
                ?: error("这个壁纸文件夹已移动或不可读取。")
        }
        val roots = if (chosen == null) buildList {
            libraries.forEach { add(File(it, "steamapps/workshop/content/$WallpaperSteamAppId")) }
            installations.forEach { add(File(it, "projects")) }
        } else if (File(chosen, "steamapps").isDirectory) {
            listOf(File(chosen, "steamapps/workshop/content/$WallpaperSteamAppId"),
                File(chosen, "steamapps/common/wallpaper_engine/projects"))
        } else if (File(chosen, "projects").isDirectory) listOf(File(chosen, "projects")) else listOf(chosen)

        val projects = linkedMapOf<String, LocalWallpaperEngineProject>()
        for (root in roots.distinct().filter(File::isDirectory)) {
            currentCoroutineContext().ensureActive()
            val projectDirectories = if (File(root, "project.json").isFile) listOf(root) else {
                val children = directDirectories(root)
                if (root.name == "projects") children + children.flatMap(::directDirectories) else children
            }
            for (directory in projectDirectories) {
                currentCoroutineContext().ensureActive()
                if (root.name == WallpaperSteamAppId && directory != root && !WorkshopId.matches(directory.name)) continue
                val project = runCatching { readWallpaperProject(directory) }.getOrNull() ?: continue
                projects.putIfAbsent(project.id.lowercase(), project)
            }
        }
        LocalWallpaperEngineLibrary(installations.any { engineExecutable(it) != null }, running != null,
            projects.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }))
    }

internal suspend fun useLocalWallpaperEngineMedia(project: LocalWallpaperEngineProject, store: WallpaperStore) =
    withContext(Dispatchers.IO) {
        val metadata = WallpaperEnginePackage.readProject(project.directory)
        val kind = wallpaperEngineKind(metadata.type).media ?: error("此项目请交给 Wallpaper Engine 播放。")
        val media = WallpaperEnginePackage.projectFile(project.directory, metadata.main.replace('\\', '/'))
        WallpaperEnginePackage.verifyOriginal(media, kind)
        store.referenceWorkshopMedia(media.path, kind, project.title)
    }

internal suspend fun setLocalWallpaperEngineDesktop(project: LocalWallpaperEngineProject) = withContext(Dispatchers.IO) {
    check(isWindowsWallpaperEngineHost)
    val engine = runningWallpaperEngine(steamLibraries()) ?: error("请先打开 Wallpaper Engine，再设置桌面。")
    val metadata = WallpaperEnginePackage.readProject(project.directory)
    val type = wallpaperEngineKind(metadata.type)
    require(type.canUseOnDesktop) { "此项目无法从漫流应用到桌面。" }
    val media = WallpaperEnginePackage.projectFile(project.directory, metadata.main.replace('\\', '/'))
    if (type.media != null) WallpaperEnginePackage.verifyOriginal(media, type.media)
    if (type == LocalWallpaperEngineKind.SCENE) require(media.extension.lowercase() in setOf("json", "pkg")) {
        "这个场景没有可用的 Wallpaper Engine 场景文件。"
    }
    if (type == LocalWallpaperEngineKind.WEB) require(media.extension.lowercase() in setOf("html", "htm")) {
        "这个网页壁纸没有可用的 HTML 入口。"
    }
    val wallpaper = if (type.media != null) media
        else WallpaperEnginePackage.projectFile(project.directory, "project.json")
    currentCoroutineContext().ensureActive()
    // Official controller only. The running engine owns the requested desktop change.
    val process = ProcessBuilder(engine.path, "-control", "openWallpaper", "-file", wallpaper.path)
        .directory(engine.parentFile)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    process.outputStream.close()
    if (process.waitFor(3, TimeUnit.SECONDS)) check(process.exitValue() == 0) {
        "Wallpaper Engine 没有接收桌面壁纸请求。"
    }
}

private fun readWallpaperProject(directory: File): LocalWallpaperEngineProject {
    val root = directory.canonicalFile
    val metadata = WallpaperEnginePackage.readProject(root)
    val kind = wallpaperEngineKind(metadata.type)
    val preview = (listOf(metadata.preview, "preview.jpg", "preview.png", "preview.webp", "preview.gif") +
        listOfNotNull(metadata.main.takeIf { kind == LocalWallpaperEngineKind.IMAGE })).asSequence()
        .filter(String::isNotBlank)
        .distinct()
        .mapNotNull { relative ->
            if (relative.substringAfterLast('.', "").lowercase() !in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")) {
                null
            } else runCatching { WallpaperEnginePackage.projectFile(root, relative.replace('\\', '/')) }.getOrNull()
        }
        .firstOrNull { it.length() in 1..16L * 1024 * 1024 }
    val title = metadata.title.filterNot { it.isISOControl() }.trim().take(180).ifBlank { root.name }
    return LocalWallpaperEngineProject(root, title, kind, preview)
}

private fun wallpaperEngineKind(type: String): LocalWallpaperEngineKind = when (type) {
    "image", "picture" -> LocalWallpaperEngineKind.IMAGE
    "video" -> LocalWallpaperEngineKind.VIDEO
    "scene" -> LocalWallpaperEngineKind.SCENE
    "web" -> LocalWallpaperEngineKind.WEB
    "application" -> LocalWallpaperEngineKind.APPLICATION
    else -> LocalWallpaperEngineKind.UNKNOWN
}

private fun directDirectories(parent: File): List<File> =
    parent.listFiles().orEmpty().mapNotNull { child ->
        if (!child.isDirectory) null else runCatching { child.canonicalFile }
            .getOrNull()?.takeIf { it == child.absoluteFile }
    }

private fun runningWallpaperEngine(libraries: List<File>): File? {
    val registered = wallpaperInstallations(libraries, null)
    return runCatching {
        ProcessHandle.allProcesses().use { processes ->
            processes.iterator().asSequence().mapNotNull { it.info().command().orElse(null) }
                .map(::File).filter { it.name.lowercase() in WallpaperExecutableNames && it.isAbsolute && it.isFile }
                .mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
                .firstOrNull { engine ->
                    val root = engine.parentFile ?: return@firstOrNull false
                    root in registered || hasWallpaperManifest(root)
                }
        }
    }.getOrNull()
}

private fun hasWallpaperManifest(installation: File): Boolean {
    val common = installation.parentFile ?: return false
    val steamApps = common.parentFile ?: return false
    if (!common.name.equals("common", true) || !steamApps.name.equals("steamapps", true)) return false
    val metadata = boundedText(File(steamApps, "appmanifest_$WallpaperSteamAppId.acf")) ?: return false
    val folder = SteamInstallDirectory.find(metadata)?.groupValues?.get(1) ?: "wallpaper_engine"
    return installation.name.equals(folder, true)
}

private fun steamLibraries(): List<File> {
    val steamRoots = listOfNotNull(
        steamRegistry(WinReg.HKEY_CURRENT_USER, "Software\\Valve\\Steam", "SteamPath"),
        steamRegistry(WinReg.HKEY_LOCAL_MACHINE, "Software\\WOW6432Node\\Valve\\Steam", "InstallPath"),
        steamRegistry(WinReg.HKEY_LOCAL_MACHINE, "Software\\Valve\\Steam", "InstallPath"),
        System.getenv("ProgramFiles(x86)")?.let { File(it, "Steam").path },
        System.getenv("ProgramFiles")?.let { File(it, "Steam").path },
    ).mapNotNull(::steamFolder).distinct()
    return buildList {
        addAll(steamRoots)
        for (root in steamRoots) {
            val metadata = boundedText(File(root, "steamapps/libraryfolders.vdf")) ?: continue
            val folders = SteamLibraryPath.findAll(metadata).toList().ifEmpty {
                OldSteamLibraryPath.findAll(metadata).toList()
            }
            folders.mapNotNullTo(this) { steamFolder(it.groupValues[1].replace("\\\\", "\\")) }
        }
    }.distinct()
}

private fun steamRegistry(root: WinReg.HKEY, key: String, value: String): String? =
    runCatching { Advapi32Util.registryGetStringValue(root, key, value) }.getOrNull()

private fun steamFolder(path: String): File? = runCatching {
    File(path).takeIf(File::isAbsolute)?.canonicalFile?.takeIf { File(it, "steamapps").isDirectory }
}.getOrNull()

private fun wallpaperInstallations(libraries: List<File>, running: File?): List<File> = buildList {
    running?.parentFile?.let(::add)
    for (library in libraries) {
        val steamApps = File(library, "steamapps")
        val manifest = boundedText(File(steamApps, "appmanifest_$WallpaperSteamAppId.acf"))
        val installFolder = manifest?.let { SteamInstallDirectory.find(it)?.groupValues?.get(1) }
            ?.takeIf { it.length <= 120 && it !in setOf(".", "..") && it.none { c -> c in "/\\:" || c.isISOControl() } }
            ?: "wallpaper_engine"
        val candidate = File(steamApps, "common/$installFolder")
        runCatching { candidate.canonicalFile }.getOrNull()?.takeIf(File::isDirectory)?.let(::add)
    }
}.distinct()

private fun engineExecutable(directory: File): File? =
    WallpaperExecutableNames.asSequence().map { File(directory, it) }.firstOrNull(File::isFile)

private fun boundedText(file: File): String? = runCatching {
    file.takeIf { it.isFile && it.length() in 1..4L * 1024 * 1024 }?.readText(Charsets.UTF_8)
}.getOrNull()
