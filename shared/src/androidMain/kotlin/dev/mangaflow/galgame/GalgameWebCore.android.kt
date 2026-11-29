package dev.mangaflow.galgame

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.WebView
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.randomUuid
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

internal const val GAL_WEB_TITLE = "吉里吉里网页核心"
internal const val GAL_WEB_TREE = "authorizedTree"
internal const val GAL_WEB_GAME = "libraryId"
internal const val GAL_WEB_NAME = "gameTitle"
internal const val GAL_WEB_MAX_MIB = 128

private const val RELEASE_URL =
    "https://github.com/krkrsdl2/krkrsdl2/releases/download/latest/krkrsdl2-web.zip"
private const val RELEASE_SHA256 = "99026b1b05145157ff133c77c601d9660533fc1400579ce138d97174da70edf8"
private const val MAX_ZIP_BYTES = 4 * 1024 * 1024

internal data class GalWebAsset(val bytes: Long, val sha256: String, val mime: String)
internal val galWebAssets = mapOf(
    "index.html" to GalWebAsset(23522L, "56c7015ef88293b788ba00a0d0db56ec3f5fdf9ba55c3575884557fe5dce042f", "text/html"),
    "krkrsdl2.js" to GalWebAsset(5558750L, "1dad576c7ee2a9c15b4e58514d84eb124515e237676c2035298ccfdbaa5794c1", "application/javascript"),
    "krkrsdl2.wasm" to GalWebAsset(11023680L, "806c60dee4cca5fcbb6cf16680a245f1b32a6172156ec2cd756f2c610226d6f2", "application/wasm"),
)

private val installLock = Mutex()
private val downloadHosts = setOf("github.com", "release-assets.githubusercontent.com",
    "objects.githubusercontent.com", "github-releases.githubusercontent.com")
private val webCoreClient = OkHttpClient.Builder()
    .followSslRedirects(false)
    .connectTimeout(20L, TimeUnit.SECONDS)
    .callTimeout(45L, TimeUnit.SECONDS)
    .addNetworkInterceptor { chain ->
        val url = chain.request().url
        require(url.isHttps && url.host in downloadHosts && url.port == 443 &&
            url.username.isEmpty() && url.password.isEmpty()) { "核心下载跳转到了未登记的地址。" }
        chain.proceed(chain.request())
    }
    .build()

private val xp3Header = byteArrayOf(0x58, 0x50, 0x33, 0x0d, 0x0a, 0x20, 0x0a, 0x1a, 0x8b.toByte(), 0x67, 0x01)
private val gameDocumentColumns = arrayOf(
    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
    DocumentsContract.Document.COLUMN_MIME_TYPE,
    DocumentsContract.Document.COLUMN_SIZE,
)

internal data class GalWebGameData(val uri: Uri, val length: Long)
internal fun galWebCoreDir(context: PlatformContext) =
    File(context.filesDir, "galgame-runtime/krkrsdl2-web-${RELEASE_SHA256.take(12)}")

/** Cheap UI signal. Every launch and install hashes the files on the I/O dispatcher. */
internal fun isGalgameWebCoreInstalled(context: PlatformContext): Boolean {
    val directory = galWebCoreDir(context)
    return galWebAssets.all { (name, asset) ->
        val file = File(directory, name)
        file.isFile && file.length() == asset.bytes
    }
}

internal suspend fun galWebCoreVerified(context: PlatformContext): Boolean = withContext(Dispatchers.IO) {
    if (!isGalgameWebCoreInstalled(context)) return@withContext false
    val directory = galWebCoreDir(context)
    galWebAssets.all { (name, asset) ->
        runCatching { File(directory, name).inputStream().buffered().use { hashStream(it) } == asset.sha256 }
            .getOrDefault(false)
    }
}

internal suspend fun installGalWebCore(context: PlatformContext, progress: suspend (Float?) -> Unit) =
    withContext(Dispatchers.IO) {
        installLock.withLock {
            if (!galWebCoreVerified(context)) {
                val archive = downloadCore(progress)
                val target = galWebCoreDir(context)
                val parent = checkNotNull(target.parentFile)
                check(parent.isDirectory || parent.mkdirs()) { "无法创建内置核心目录。" }
                val temporary = File(parent, ".incoming-${randomUuid()}")
                check(temporary.mkdir()) { "无法创建内置核心暂存目录。" }
                try {
                    unpackCore(archive, temporary)
                    currentCoroutineContext().ensureActive()
                    if (target.exists()) clearCoreDirectory(target)
                    check(temporary.renameTo(target)) { "无法保存已经校验的核心文件。" }
                } finally {
                    if (temporary.exists()) clearCoreDirectory(temporary)
                }
            }
        }
    }

private suspend fun downloadCore(progress: suspend (Float?) -> Unit): ByteArray = coroutineScope {
    progress(null)
    val call = webCoreClient.newCall(Request.Builder().url(RELEASE_URL).build())
    val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
        try { awaitCancellation() } finally { call.cancel() }
    }
    try {
        readCoreResponse(call, progress)
    } finally {
        cancellation.cancel()
    }
}

private suspend fun readCoreResponse(call: okhttp3.Call, progress: suspend (Float?) -> Unit): ByteArray =
    call.execute().use { response ->
        check(response.isSuccessful) { "核心下载暂不可用，请稍后重试（HTTP ${response.code}）。" }
        val body = response.body
        val total = body.contentLength().takeIf { it in 1..MAX_ZIP_BYTES.toLong() }
        val saved = ByteArrayOutputStream()
        var lastProgress = 0L
        body.byteStream().use { source ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = source.read(buffer)
                if (count < 0) break
                check(saved.size() + count <= MAX_ZIP_BYTES) { "核心下载超出了预期大小。" }
                saved.write(buffer, 0, count)
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastProgress >= 160L) {
                    progress(total?.let { (saved.size().toFloat() / it).coerceIn(0f, 1f) })
                    lastProgress = now
                }
            }
        }
        val bytes = saved.toByteArray()
        check(hashStream(ByteArrayInputStream(bytes)) == RELEASE_SHA256) {
            "下载的核心与当前漫流验证的版本不一致，请使用更新后的漫流。"
        }
        progress(1f)
        bytes
    }

private suspend fun unpackCore(archive: ByteArray, target: File) {
    val seen = mutableSetOf<String>()
    ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
        val buffer = ByteArray(64 * 1024)
        var current = zip.nextEntry
        while (current != null) {
            currentCoroutineContext().ensureActive()
            val name = current.name
            val asset = galWebAssets[name]
                ?: error("核心档案包含不受支持的文件。")
            check(!current.isDirectory && seen.add(name)) { "核心档案的内容不正确。" }
            val file = File(target, name)
            var received = 0L
            file.outputStream().buffered().use { output ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = zip.read(buffer)
                    if (count < 0) break
                    received += count
                    check(received <= asset.bytes) { "核心文件超出了预期大小。" }
                    output.write(buffer, 0, count)
                }
            }
            check(received == asset.bytes && file.inputStream().buffered().use { hashStream(it) } == asset.sha256) {
                "核心文件校验失败。"
            }
            zip.closeEntry()
            current = zip.nextEntry
        }
    }
    check(seen == galWebAssets.keys) { "核心档案缺少必要文件。" }
}

private fun clearCoreDirectory(directory: File) {
    galWebAssets.keys.forEach { File(directory, it).delete() }
    directory.delete()
}

private fun hashStream(stream: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = stream.read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
    }
    return digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}

internal suspend fun checkGalWebGameData(context: PlatformContext, text: String): GalWebGameData =
    withContext(Dispatchers.IO) {
        val tree = Uri.parse(text)
        require(tree.scheme == "content" && DocumentsContract.isTreeUri(tree) && tree.authority in
            setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents")) {
            "请在漫流中授权本机存储里的游戏文件夹。"
        }
        val resolver = context.contentResolver
        require(resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission }) {
            "游戏文件夹的读取授权已失效，请重新选择。"
        }
        val parentId = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        var archive: GalWebGameData? = null
        var packageParts = 0
        var looseStartup = false
        resolver.query(children, gameDocumentColumns, null, null, null)?.use { entries ->
            while (entries.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (entries.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val name = entries.getString(1).orEmpty()
                if (name.equals("startup.tjs", ignoreCase = true)) looseStartup = true
                if (!name.endsWith(".xp3", ignoreCase = true)) continue
                packageParts++
                if (name.equals("data.xp3", ignoreCase = true)) {
                    val length = if (entries.isNull(3)) -1L else entries.getLong(3)
                    archive = GalWebGameData(
                        DocumentsContract.buildDocumentUriUsingTree(tree, entries.getString(0)), length,
                    )
                }
            }
        } ?: error("无法读取已授权的游戏文件夹。")
        require(packageParts == 1 && !looseStartup && archive != null) {
            "内置核心需要独立的 data.xp3。存在多个 XP3、外置启动脚本的游戏请改用其他运行方式。"
        }
        val data = checkNotNull(archive)
        val size = data.length.takeIf { it > 0 } ?: resolver.openAssetFileDescriptor(data.uri, "r")?.use { it.length }
        require(size != null && size in xp3Header.size.toLong()..(GAL_WEB_MAX_MIB * 1024L * 1024L)) {
            "内置核心需要可读取且不超过 ${GAL_WEB_MAX_MIB} MB 的 data.xp3。"
        }
        val header = resolver.openInputStream(data.uri)?.use { source ->
            ByteArray(xp3Header.size).also { DataInputStream(source).readFully(it) }
        }
        require(header?.contentEquals(xp3Header) == true) { "选中的 data.xp3 未通过吉里吉里档案头检查。" }
        GalWebGameData(data.uri, size)
    }

internal suspend fun launchGalgameWeb(context: PlatformContext, game: GalGame): GalLaunchResult {
    if (WebView.getCurrentWebViewPackage() == null) {
        return GalLaunchResult(GalLaunchStatus.FAILED, "系统 WebView 不可用，请启用 Android System WebView 后重试。")
    }
    if (!galWebCoreVerified(context)) return GalLaunchResult(GalLaunchStatus.SETUP_REQUIRED, "请先下载${GAL_WEB_TITLE}。")
    val tree = game.folderUri
        ?: return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请先选择包含独立 data.xp3 的游戏目录。")
    try {
        checkGalWebGameData(context, tree)
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, failure.message ?: "无法读取该游戏的 data.xp3。")
    }
    val intent = Intent(context, GalgameWebActivity::class.java)
        .putExtra(GAL_WEB_TREE, tree).putExtra(GAL_WEB_GAME, game.id).putExtra(GAL_WEB_NAME, game.title)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return withContext(Dispatchers.Main.immediate) {
        if (startGalWebActivity(context, intent)) GalLaunchResult(GalLaunchStatus.HANDED_OFF, "正在漫流内加载游戏。")
        else GalLaunchResult(GalLaunchStatus.FAILED, "无法打开漫流内置播放器。")
    }
}

internal fun openGalgameWebSetup(context: PlatformContext): Boolean =
    startGalWebActivity(context, Intent(context, GalgameWebActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

private fun startGalWebActivity(context: PlatformContext, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
