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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

private const val ENGINEHOST = "dev.enginehost"
private const val WINLATOR = "com.winlator"
private const val GAMENATIVE = "app.gamenative"
private const val LOCAL_STORAGE_PROVIDER = "com.android.externalstorage.documents"
private const val MAX_FOLDERS = 128
private const val MAX_ENTRIES = 4_096
private const val MAX_DEPTH = 3
private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")

internal actual val galPlatformAvailable: Boolean = true

internal actual fun galPlatformRunners(): List<GalRunner> =
    listOf(GalRunner.ANDROID_APP, GalRunner.KIRIKIRI_WEB, GalRunner.ENGINEHOST, GalRunner.WINLATOR,
        GalRunner.PPSSPP, GalRunner.STEAM)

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
        val id = treeId(tree) ?: error("请选择游戏的本地文件夹。")
        val title = treeFolderName(context, tree, id)
            ?: error("无法读取游戏文件夹，请重新选择。")
        val documents = collectGameDocuments(context, tree, id)
        retainGameFolder(context, tree)
        val paths = documents.map(GameDocument::path)
        GalFolder(
            uri = tree.toString(),
            title = title,
            engine = detectGalEngine(paths),
            executables = rankGalExecutables(paths, title),
            cover = findGameImage(tree, documents, listOf("cover", "poster", "folder", "封面", "海报")),
            artwork = findGameImage(tree, documents, listOf("artwork", "banner", "background", "hero", "横幅", "背景")),
            runnerPathAvailable = sharedGamePath(context, tree) != null,
        )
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

internal actual suspend fun launchGalGame(
    context: PlatformContext,
    game: GalGame,
    runner: GalRunner,
): GalLaunchResult = when (runner) {
    GalRunner.ANDROID_APP -> launchAndroidGalApp(context, game)
    GalRunner.PPSSPP -> launchGalPspGame(context, game)
    GalRunner.KIRIKIRI_WEB -> launchGalgameWeb(context, game)
    else -> dispatchAndroidGalGame(context, game, runner)
}

internal suspend fun prepareAndroidGalEngineCore(context: PlatformContext, game: GalGame): GalLaunchResult =
    dispatchAndroidGalGame(context, game, GalRunner.ENGINEHOST, installCore = true)

private suspend fun dispatchAndroidGalGame(
    context: PlatformContext,
    game: GalGame,
    runner: GalRunner,
    installCore: Boolean = false,
): GalLaunchResult = withContext(Dispatchers.IO) {
    val intent = androidGalDispatchIntent(runner)
        ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "当前 Android 设备不支持这种运行方式。")
    when (runner) {
        GalRunner.STEAM -> {
            val appId = game.steamId?.takeIf { it > 0 }
                ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请先填写此游戏的 Steam App ID。")
            intent.putExtra("app_id", appId).putExtra("game_source", "STEAM")
        }
        else -> {
            val tree = game.folderUri?.let(Uri::parse)
                ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请先选择已解压的游戏文件夹。")
            val path = sharedGamePath(context, tree)
                ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY,
                    "运行器需要实际的本地目录。请在系统选择器里从内部存储或 SD 卡选择游戏文件夹。")
            if (tree.scheme == "content") {
                val id = treeId(tree)
                if (id == null || treeFolderName(context, tree, id) == null) {
                    return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "游戏文件夹已移动或授权失效，请重新选择。")
                }
            }
            if (runner == GalRunner.ENGINEHOST) {
                intent.putExtra("path", path.path)
                // Enginehost resolves the game, checks caller access, and verifies the signed core.
                intent.putExtra("autoinstallPlugin", installCore)
            } else {
                val exe = galRelativePath(game.executable)?.takeIf { it.endsWith(".exe", ignoreCase = true) }
                    ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请先选定游戏启动用的 EXE。")
                if (!executableInTree(context, tree, exe)) {
                    return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "启动文件已移动或无法读取，请重新选择 EXE。")
                }
                // Winlator-CN v0.4.11.2 exposes this component. Its own container and confirmation settings still apply.
                intent.putExtra("dir_path", path.path).putExtra("exe_path", exe)
            }
        }
    }
    val label = when (runner) {
        GalRunner.ENGINEHOST -> "Enginehost"
        GalRunner.WINLATOR -> "Winlator-CN"
        else -> "GameNative"
    }
    if (!canDispatch(context, intent)) {
        return@withContext if (androidGalInstalledRuntime(context, runner) != null) {
            GalLaunchResult(GalLaunchStatus.SETUP_REQUIRED, "当前 $label 版本的外部启动入口不可用，请更新或检查运行器设置。")
        } else GalLaunchResult(GalLaunchStatus.RUNNER_MISSING, "请先安装支持外部启动的 $label。")
    }
    withContext(Dispatchers.Main.immediate) {
        when {
            startRunner(context, intent) -> GalLaunchResult(GalLaunchStatus.HANDED_OFF, "已请求 $label 启动。首次使用请按运行器提示完成配置。")
            else -> GalLaunchResult(GalLaunchStatus.FAILED, "无法打开 $label，请检查运行器是否启用并重试。")
        }
    }
}

internal actual fun openGalRunnerSetup(context: PlatformContext, game: GalGame, runner: GalRunner): Boolean {
    if (runner == GalRunner.KIRIKIRI_WEB) return openGalgameWebSetup(context)
    if (runner == GalRunner.PPSSPP) return galPspRunnerIntent(context)?.let { startRunner(context, it) } == true
    if (runner == GalRunner.ENGINEHOST) {
        val path = game.folderUri?.let(Uri::parse)?.let { sharedGamePath(context, it) }
        val configure = path?.let { enginehostIntent("CONFIGURE", it) }
        if (configure != null && canDispatch(context, configure) && startRunner(context, configure)) return true
    }
    return openAndroidGalRuntime(context, runner)
}

internal fun openAndroidGalRuntime(context: PlatformContext, runner: GalRunner): Boolean {
    val runnerPackage = androidGalRunnerPackage(runner) ?: return false
    val activity = context.packageManager.getLaunchIntentForPackage(runnerPackage) ?: return false
    return startRunner(context, activity)
}

private fun enginehostIntent(action: String, folder: File): Intent =
    Intent("$ENGINEHOST.$action").setPackage(ENGINEHOST).putExtra("path", folder.path)

private fun androidGalRunnerPackage(runner: GalRunner): String? = when (runner) {
    GalRunner.ENGINEHOST -> ENGINEHOST
    GalRunner.WINLATOR -> WINLATOR
    GalRunner.STEAM -> GAMENATIVE
    else -> null
}

private fun androidGalDispatchIntent(runner: GalRunner): Intent? = when (runner) {
    GalRunner.ENGINEHOST -> Intent("$ENGINEHOST.LAUNCH").setPackage(ENGINEHOST)
    GalRunner.WINLATOR -> Intent().setClassName(WINLATOR, "$WINLATOR.ExternalLaunchActivity")
    GalRunner.STEAM -> Intent("$GAMENATIVE.LAUNCH_GAME").setPackage(GAMENATIVE)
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
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
