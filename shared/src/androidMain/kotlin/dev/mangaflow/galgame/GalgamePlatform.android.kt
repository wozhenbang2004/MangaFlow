package dev.mangaflow.galgame

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

private const val ENGINEHOST = "dev.enginehost"
private const val WINLATOR = "com.winlator"
private const val LOCAL_STORAGE_PROVIDER = "com.android.externalstorage.documents"
private const val MAX_FOLDERS = 128
private const val MAX_ENTRIES = 4_096
private const val MAX_DEPTH = 3
private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")

internal actual val galPlatformAvailable: Boolean = true

private data class GameDocument(val id: String, val path: String)
private data class GameDirectory(val id: String, val path: String, val depth: Int)

private val documentColumns = arrayOf(
    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
    DocumentsContract.Document.COLUMN_MIME_TYPE,
)

internal actual suspend fun inspectGalFolder(context: PlatformContext, uri: String): GalFolder =
    withContext(Dispatchers.IO) {
        val tree = Uri.parse(uri)
        if (tree.scheme == "file") {
            val root = managedGalgameFolder(context, uri) ?: error("找不到此作品的受管安装记录。")
            val paths = managedGalPaths(root.toFile())
            return@withContext inspectAndroidGalEdition(context, GalFolder(uri, root.fileName.toString(),
                detectGalEngine(paths), rankGalExecutables(paths, root.fileName.toString()), null, null))
        }
        val id = treeId(tree) ?: error("请选择游戏的本地文件夹。")
        val title = treeFolderName(context, tree, id)
            ?: error("无法读取游戏文件夹，请重新选择。")
        val documents = collectGameDocuments(context, tree, id)
        retainGameFolder(context, tree)
        val paths = documents.map(GameDocument::path)
        val engine = detectGalEngine(paths)
        inspectAndroidGalEdition(context, GalFolder(
            uri = tree.toString(),
            title = title,
            engine = engine,
            executables = rankGalExecutables(paths, title),
            cover = findGameImage(tree, documents, listOf("cover", "poster", "folder", "封面", "海报")),
            artwork = findGameImage(tree, documents, listOf("artwork", "banner", "background", "hero", "横幅", "背景")),
            runnerPathAvailable = sharedGamePath(context, tree) != null,
        ))
    }

internal suspend fun androidKirikiriWebDataAvailable(context: PlatformContext, tree: String): Boolean = try {
    checkGalWebGameData(context, tree)
    true
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    false
}

private fun treeId(tree: Uri): String? =
    if (tree.scheme == "content" && DocumentsContract.isTreeUri(tree)) {
        runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull()
    } else null

private fun treeFolderName(context: PlatformContext, tree: Uri, id: String): String? = runCatching {
    val document = DocumentsContract.buildDocumentUriUsingTree(tree, id)
    context.contentResolver.query(document, documentColumns, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst() || cursor.getString(2) != DocumentsContract.Document.MIME_TYPE_DIR) null
        else cursor.getString(1)?.takeIf(String::isNotBlank)
            ?: id.substringAfterLast('/').substringAfterLast(':').ifBlank { "本地游戏" }
    }
}.getOrNull()

private fun retainGameFolder(context: PlatformContext, tree: Uri) {
    val resolver = context.contentResolver
    try {
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } catch (_: SecurityException) {
        require(resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission }) {
            "系统没有为此文件夹保留读取授权，请从内部存储或 SD 卡重新选择。"
        }
    }
}

private suspend fun collectGameDocuments(
    context: PlatformContext,
    tree: Uri,
    rootId: String,
): List<GameDocument> {
    val files = mutableListOf<GameDocument>()
    val pending = ArrayDeque<GameDirectory>()
    val visited = mutableSetOf(rootId)
    pending.addLast(GameDirectory(rootId, "", 0))
    var rows = 0
    while (pending.isNotEmpty() && rows < MAX_ENTRIES) {
        currentCoroutineContext().ensureActive()
        val directory = pending.removeFirst()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, directory.id)
        val cursor = context.contentResolver.query(children, documentColumns, null, null, null)
        if (cursor == null) {
            if (directory.depth == 0) error("无法读取游戏文件夹，请检查系统授权。")
            continue
        }
        cursor.use {
            while (rows < MAX_ENTRIES && it.moveToNext()) {
                rows++
                currentCoroutineContext().ensureActive()
                val id = it.getString(0)?.takeIf(String::isNotBlank) ?: continue
                val name = it.getString(1)?.takeIf(String::isNotBlank) ?: continue
                if (name.any { ch -> ch == '/' || ch == '\\' }) continue
                val path = galRelativePath(if (directory.path.isEmpty()) name else "${directory.path}/$name") ?: continue
                if (it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (directory.depth < MAX_DEPTH && visited.size < MAX_FOLDERS &&
                        !name.startsWith(".") && visited.add(id)) {
                        pending.addLast(GameDirectory(id, path, directory.depth + 1))
                    }
                } else files.add(GameDocument(id, path))
            }
        }
    }
    return files
}

private fun findGameImage(tree: Uri, documents: List<GameDocument>, names: List<String>): String? {
    return documents.asSequence().mapNotNull { file ->
        val name = file.path.substringAfterLast('/')
        val index = names.indexOf(name.substringBeforeLast('.').lowercase())
        val extension = name.substringAfterLast('.', "").lowercase()
        if (index >= 0 && extension in imageExtensions) Triple(file, index, file.path.count { it == '/' })
        else null
    }.minWithOrNull(compareBy({ it.third }, { it.second }, { it.first.path.lowercase() }))
        ?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it.first.id).toString() }
}

/** Android's SAF grant is for MangaFlow. Runners accept a shared path and obtain their own access. */
@Suppress("DEPRECATION")
private fun sharedGamePath(context: PlatformContext, tree: Uri): File? {
    if (tree.scheme == "file") return managedGalgameFolder(context, tree.toString())?.toFile()
    if (tree.authority != LOCAL_STORAGE_PROVIDER) return null
    val id = treeId(tree) ?: return null
    val volumeId = id.substringBefore(':')
    val relative = galRelativePath(id.substringAfter(':', "")) ?: return null
    val pathSegments = relative.split('/')
    if (pathSegments[0].equals("Android", true) &&
        (pathSegments.getOrNull(1).equals("data", true) || pathSegments.getOrNull(1).equals("obb", true))) return null

    val storage = if (volumeId.equals("primary", ignoreCase = true)) {
        Environment.getExternalStorageDirectory()
    } else {
        val manager = context.getSystemService(StorageManager::class.java) ?: return null
        val volume = manager.storageVolumes.firstOrNull { it.uuid.equals(volumeId, ignoreCase = true) } ?: return null
        if (Build.VERSION.SDK_INT >= 30) volume.directory
        else volume.uuid?.takeIf { it.matches(Regex("[0-9a-fA-F]+(?:-[0-9a-fA-F]+)*")) }?.let { File("/storage", it) }
    } ?: return null
    return File(storage, relative).absoluteFile
}

private fun executableInTree(context: PlatformContext, tree: Uri, relative: String): Boolean = runCatching {
    if (tree.scheme == "file") {
        val directory = managedGalgameFolder(context, tree.toString()) ?: return@runCatching false
        val executable = directory.resolve(relative).toRealPath()
        return@runCatching executable.startsWith(directory) &&
            Files.isRegularFile(executable) && Files.isReadable(executable)
    }
    val id = treeId(tree) ?: return@runCatching false
    val document = DocumentsContract.buildDocumentUriUsingTree(tree, "$id/$relative")
    context.contentResolver.query(document, arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)
        ?.use { it.moveToFirst() && it.getString(0) != DocumentsContract.Document.MIME_TYPE_DIR } == true
}.getOrDefault(false)

/** Explicit library check only. Never take a new grant, install a core, or hand a URI to an app. */
internal actual suspend fun galEntryProblem(context: PlatformContext, game: GalGame, runner: GalRunner): String? =
    withContext(Dispatchers.IO) {
        if (game.saveFolderUri != null && !hasAndroidGalSaveAccess(context, game))
            return@withContext "存档目录不可读写，请到「管理存档」重新授权"
        if ((runner == GalRunner.KIRIKIRI_WEB || runner == GalRunner.RENPY || runner == GalRunner.LOCAL_HTML) &&
            android.webkit.WebView.getCurrentWebViewPackage() == null) return@withContext "请启用系统 WebView"
        if (runner == GalRunner.ANDROID_APP) {
            val installed = isGalAppShortcutInstalled(context, game.androidPackageName, game.androidSigningKey, game.androidVersionCode)
            return@withContext if (installed) null else "未找到签名、版本和启动入口均匹配的应用，请检查安装"
        }
        if (runner == GalRunner.PPSSPP) return@withContext when {
            Uri.parse(game.pspDocumentUri.orEmpty()).authority != LOCAL_STORAGE_PROVIDER ->
                "文件来自其他提供方，请在启动时核对授权"
            validGalPspFile(context, game) == null -> "文件不可读，请重新选择 PSP 文件"
            installedGalPspRuntime(context)?.launchAvailable != true -> "请安装或更新 PPSSPP"
            else -> null
        }
        val uri = game.folderUri ?: return@withContext "请先关联游戏目录"
        val tree = Uri.parse(uri)
        if (tree.scheme == "file") {
            if (managedGalgameFolder(context, uri, migrate = false) == null)
                return@withContext "未核实托管安装，请在编辑作品中重新识别"
        } else {
            if (tree.authority != LOCAL_STORAGE_PROVIDER) return@withContext "其他提供方的目录请在启动时核对授权"
            val id = treeId(tree)
            if (id == null || context.contentResolver.persistedUriPermissions.none { it.uri == tree && it.isReadPermission } ||
                treeFolderName(context, tree, id) == null) return@withContext "游戏目录已移动或授权失效，请重新定位"
        }
        val folder = GalFolder(uri, game.title, game.engine, emptyList(), null, null)
        when (runner) {
            GalRunner.WINLATOR, GalRunner.ENGINEHOST -> {
                val path = sharedGamePath(context, tree) ?: return@withContext "此运行器需要真实的本机游戏目录"
                if (runner == GalRunner.WINLATOR) {
                    validateGalWindowsLaunch(context, game, runner)?.let { return@withContext it }
                } else {
                    val paths = treeId(tree)?.let { collectGameDocuments(context, tree, it).map(GameDocument::path) }
                        ?: managedGalPaths(path)
                    if (detectGalEngine(paths) != game.engine) return@withContext "引擎文件有变化，请重新识别发行版"
                }
                if (androidGalInstalledRuntime(context, runner)?.launchAvailable != true)
                    "请安装或启用 ${runner.title} 的外部入口" else null
            }
            GalRunner.KIRIKIRI_NATIVE, GalRunner.ONS_NATIVE -> {
                val core = GalNativeCore.entries.first { it.runner == runner }
                core.deviceIssue() ?: when {
                    !hasGalNativeCore(context, core) -> "请在运行器管理中准备 ${runner.title}"
                    inspectGalNativeRunner(context, folder) != runner -> "未找到匹配的引擎文件，请重新识别发行版"
                    else -> null
                }
            }
            GalRunner.KIRIKIRI_WEB -> when {
                !isGalgameWebCoreInstalled(context) -> "请在运行器管理中准备吉里吉里 Web 核心"
                !androidKirikiriWebDataAvailable(context, uri) -> "未确认可用的 data.xp3，请重新识别发行版"
                else -> null
            }
            GalRunner.RENPY -> {
                val version = inspectGalRenpyEdition(context, folder)
                val release = version?.let(galRenpyReleases::get)
                when {
                    release == null || version != game.androidEdition?.renpyVersion ->
                        "Ren’Py 版本不匹配，请重新识别发行版"
                    countGalRenpyArchives(context, release) != 2 ->
                        "请在运行器管理中准备 Ren’Py $version 的本机组件"
                    else -> null
                }
            }
            GalRunner.LOCAL_HTML -> {
                val release = inspectGalLocalHtml(context, folder)
                if (release?.identity == null || release.identity != game.androidEdition?.htmlIdentity ||
                    release.entry != game.androidEdition?.htmlEntry) "网页游戏入口或内容已变化，请重新识别发行版" else null
            }
            else -> "请重新选择运行方式"
        }
    }

internal actual suspend fun launchGalGame(
    context: PlatformContext,
    game: GalGame,
    runner: GalRunner,
    request: GalLaunchRequest,
): GalLaunchResult {
    val target = if (runner == GalRunner.AUTO) resolveGalRunner(game) else runner
    if (target !in galRunnersForGame(game)) return unsupportedAndroidGalEntry()
    return when (target) {
        GalRunner.ANDROID_APP -> launchAndroidGalApp(context, game, request)
        GalRunner.PPSSPP -> launchGalPspGame(context, game, request)
        GalRunner.KIRIKIRI_WEB -> launchGalgameWeb(context, game, request)
        GalRunner.KIRIKIRI_NATIVE, GalRunner.ONS_NATIVE -> launchGalNative(context, game, target, request)
        GalRunner.RENPY -> launchGalRenpy(context, game, request)
        GalRunner.LOCAL_HTML -> launchGalLocalHtml(context, game, request)
        GalRunner.ENGINEHOST, GalRunner.WINLATOR -> dispatchAndroidGalGame(context, game, target, request)
        else -> unsupportedAndroidGalEntry()
    }
}

private fun unsupportedAndroidGalEntry() = GalLaunchResult(GalLaunchStatus.INVALID_ENTRY,
    "找不到可在此设备运行的入口。请选择安卓版 APK、支持的游戏目录或本机 PSP 游戏文件。")

private suspend fun dispatchAndroidGalGame(
    context: PlatformContext,
    game: GalGame,
    runner: GalRunner,
    request: GalLaunchRequest,
): GalLaunchResult = withContext(Dispatchers.IO) {
    if (runner !in galRunnersForGame(game)) return@withContext unsupportedAndroidGalEntry()
    val intent = androidGalDispatchIntent(runner)
        ?: return@withContext unsupportedAndroidGalEntry()
    val tree = game.folderUri?.let(Uri::parse)
        ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请先选择已解压的游戏文件夹。")
    val path = sharedGamePath(context, tree)
        ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY,
            "运行器需要实际的本地目录。请在系统选择器里从内部存储或 SD 卡选择游戏文件夹。")
    val documentId = treeId(tree)
    if (tree.scheme == "content" && (documentId == null || treeFolderName(context, tree, documentId) == null)) {
        return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "游戏文件夹已移动或授权失效，请重新选择。")
    }
    if (runner == GalRunner.ENGINEHOST) {
        val detected = try {
            if (documentId != null) detectGalEngine(collectGameDocuments(context, tree, documentId).map(GameDocument::path))
            else detectGalEngine(managedGalPaths(path))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (detected != game.engine) {
            return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "游戏目录缺少已确认的引擎文件，请重新选择目录。")
        }
        // Enginehost resolves the game, checks caller access, and verifies the signed core.
        intent.putExtra("path", path.path).putExtra("autoinstallPlugin", request.prepareEngineCore)
    } else {
        validateGalWindowsLaunch(context, game, runner)?.let { reason ->
            return@withContext GalLaunchResult(GalLaunchStatus.SETUP_REQUIRED, reason)
        }
        val exe = galRelativePath(game.executable)?.takeIf { it.endsWith(".exe", ignoreCase = true) }
            ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请先选定游戏启动用的 EXE。")
        if (!executableInTree(context, tree, exe)) {
            return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "启动文件已移动或无法读取，请重新选择 EXE。")
        }
        // Winlator-CN owns the container and confirmation settings for an existing local record.
        intent.putExtra("dir_path", path.path).putExtra("exe_path", exe)
    }
    val label = runner.displayTitle()
    if (!canDispatch(context, intent)) {
        return@withContext if (androidGalInstalledRuntime(context, runner) != null) {
            GalLaunchResult(GalLaunchStatus.SETUP_REQUIRED, "当前 $label 版本的外部启动入口不可用，请更新或检查运行器设置。")
        } else GalLaunchResult(GalLaunchStatus.RUNNER_MISSING, "请先安装支持外部启动的 $label。")
    }
    request.dispatch {
        when {
            startRunner(context, intent) -> GalLaunchResult(GalLaunchStatus.HANDED_OFF, "已请求 $label 启动。首次使用请按运行器提示完成配置。")
            else -> GalLaunchResult(GalLaunchStatus.FAILED, "无法打开 $label，请检查运行器是否启用并重试。")
        }
    }
}

private suspend fun managedGalPaths(folder: File): List<String> {
    val root = folder.toPath()
    val paths = mutableListOf<String>()
    val directories = ArrayDeque(listOf(root to 0))
    var inspected = 0
    while (directories.isNotEmpty() && inspected < 10_000) {
        val (directory, depth) = directories.removeFirst()
        Files.newDirectoryStream(directory).use { entries ->
            for (entry in entries) {
                currentCoroutineContext().ensureActive()
                if (inspected++ >= 10_000) break
                if (depth < 5 && Files.isDirectory(entry, NOFOLLOW_LINKS)) directories.addLast(entry to depth + 1)
                else if (Files.isRegularFile(entry, NOFOLLOW_LINKS)) paths += root.relativize(entry).joinToString("/")
            }
        }
    }
    return paths
}

private fun enginehostIntent(action: String, folder: File): Intent =
    Intent("$ENGINEHOST.$action").setPackage(ENGINEHOST).putExtra("path", folder.path)

private fun androidGalRunnerPackage(runner: GalRunner): String? = when (runner) {
    GalRunner.ENGINEHOST -> ENGINEHOST
    GalRunner.WINLATOR -> WINLATOR
    else -> null
}

private fun androidGalDispatchIntent(runner: GalRunner): Intent? = when (runner) {
    GalRunner.ENGINEHOST -> Intent("$ENGINEHOST.LAUNCH").setPackage(ENGINEHOST)
    GalRunner.WINLATOR -> Intent().setClassName(WINLATOR, "$WINLATOR.ExternalLaunchActivity")
    else -> null
}

internal data class AndroidGalInstalledRuntime(val version: String?, val launchAvailable: Boolean)

@Suppress("DEPRECATION")
internal fun androidGalInstalledRuntime(context: PlatformContext, runner: GalRunner): AndroidGalInstalledRuntime? {
    val packageName = androidGalRunnerPackage(runner) ?: return null
    val packageInfo = try {
        context.packageManager.getPackageInfo(packageName, 0)
    } catch (_: PackageManager.NameNotFoundException) {
        return null
    }
    return AndroidGalInstalledRuntime(
        version = packageInfo.versionName?.takeIf(String::isNotBlank),
        launchAvailable = androidGalDispatchIntent(runner)?.let { canDispatch(context, it) } == true,
    )
}

@Suppress("DEPRECATION")
internal fun canDispatch(context: PlatformContext, intent: Intent): Boolean {
    val info = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return false
    val expectedPackage = intent.component?.packageName ?: intent.`package`
    return info.packageName == expectedPackage && info.exported && info.enabled && info.applicationInfo.enabled &&
        (info.permission.isNullOrBlank() || context.checkSelfPermission(info.permission) == PackageManager.PERMISSION_GRANTED)
}

internal fun startRunner(context: PlatformContext, intent: Intent): Boolean = try {
    if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

internal actual fun retainGalArtwork(context: PlatformContext, uri: String) {
    val document = Uri.parse(uri)
    require(document.scheme == "content")
    val resolver = context.contentResolver
    try {
        resolver.takePersistableUriPermission(document, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } catch (_: SecurityException) {
        require(resolver.persistedUriPermissions.any { it.uri == document && it.isReadPermission })
    }
}
