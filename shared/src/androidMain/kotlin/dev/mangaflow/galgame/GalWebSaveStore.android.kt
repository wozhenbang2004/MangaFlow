package dev.mangaflow.galgame

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val StatePrefs = "gal_web_editions_v2"
private const val MaxSnapshot = 40L * 1024 * 1024
private const val Chunk = 32 * 1024
private val Edition = Regex("[0-9a-f]{64}")
private val RenpyHost = Regex("r[0-9a-f]{56}\\.kayo\\.invalid")
private val HtmlHost = Regex("h[0-9a-f]{56}\\.kayo-html\\.invalid")
private val serial = Mutex()
private val active = mutableSetOf<String>()

private fun stableOrigin(edition: String): String {
    require(Edition.matches(edition))
    return "r-" + edition.take(32) + "." + edition.drop(32) + ".kayo-galgame.invalid"
}

private fun legacyOrigin(tree: String, gameId: String): String {
    val hash = MessageDigest.getInstance("SHA-256").digest((tree + '\u0000' + gameId).encodeToByteArray())
    return "g-" + hash.take(16).joinToString("") { "%02x".format(it.toInt() and 255) } + ".kayo-galgame.invalid"
}

internal class GalWebSaveLease(val edition: String) : AutoCloseable {
    val host = stableOrigin(edition)
    private var closed = false
    override fun close() = synchronized(active) {
        if (!closed) {
            active.remove(edition)
            closed = true
        }
    }
}

internal suspend fun acquireGalWebSaveLease(context: Context, edition: String, gameId: String): GalWebSaveLease {
    var acquired: GalWebSaveLease? = null
    try {
        return withContext(Dispatchers.IO) {
            serial.withLock {
                val lease = GalWebSaveLease(edition)
                check(synchronized(active) { active.add(edition) }) { "这份游戏正在运行，请先退出已有会话。" }
                acquired = lease
                val prefs = context.getSharedPreferences(StatePrefs, 0)
                check(prefs.edit().putString("game/$gameId", edition).putBoolean("edition/$edition", true).commit()) {
                    "无法保存发行版身份。"
                }
                lease
            }
        }
    } catch (failure: Throwable) {
        acquired?.close()
        throw failure
    }
}

private fun requireIdle(edition: String) {
    check(synchronized(active) { edition !in active }) { "请先退出正在运行的游戏，再切换核心。" }
}

/** Called before a game changes its selected runner. A failure leaves the runner choice untouched. */
internal suspend fun prepareGalWebCoreSwitch(context: PlatformContext, game: GalGame) = withContext(Dispatchers.IO) {
    val prefs = context.getSharedPreferences(StatePrefs, 0)
    val edition = prefs.getString("game/" + game.id, null)
    val tree = game.folderUri
    serial.withLock {
        if (edition != null) {
            requireIdle(edition)
            snapshot(context, edition, stableOrigin(edition))
        }
        if (tree != null && game.hasLegacyWebEntry()) {
            val old = legacyOrigin(tree, game.id)
            if (storedEntries(context, old) > 0) {
                // A changed directory may hold a different release. Keep legacy evidence under the old origin.
                val previous = legacySnapshotDir(context, old)
                snapshotInto(context, old, previous)
                rememberLegacyTree(context, game.id, tree)
            }
        }
    }
}

/** The core manager publishes its active version only after this operation returns. */
internal suspend fun prepareInstalledGalWebCoreSwitch(context: PlatformContext) = withContext(Dispatchers.IO) {
    serial.withLock {
        check(synchronized(active) { active.isEmpty() }) { "请先退出正在运行的网页核心，再切换版本。" }
        val prefs = context.getSharedPreferences(StatePrefs, 0)
        val editions = prefs.all.keys.filter { it.startsWith("edition/") }.map { it.substringAfter('/') }
        for (edition in editions) snapshot(context, edition, stableOrigin(edition))
        // Libraries created before content identity used only the authorised URI and library ID.
        val library = GalGameLibrary(context)
        library.load()
        for (game in library.items.orEmpty()) {
            val tree = game.folderUri ?: continue
            if (!game.hasLegacyWebEntry()) continue
            val old = legacyOrigin(tree, game.id)
            if (storedEntries(context, old) > 0) snapshotInto(context, old, legacySnapshotDir(context, old))
        }
    }
}

private fun GalGame.hasLegacyWebEntry() = kirikiriWebCompatible == true ||
    kirikiriWebCompatible == null && (runner == GalRunner.KIRIKIRI_WEB || engine == GalEngine.KIRIKIRI)

private fun snapshotDir(context: Context, edition: String): File {
    require(Edition.matches(edition))
    return File(context.filesDir, "gal-web-snapshots/v2/$edition")
}

private fun legacySnapshotDir(context: Context, host: String): File =
    File(context.filesDir, "gal-web-snapshots/legacy/" + host.substringBefore('.'))

private fun rememberLegacyTree(context: Context, gameId: String, tree: String) {
    val prefs = context.getSharedPreferences(StatePrefs, 0)
    val key = "legacy/" + gameId
    val known = prefs.getStringSet(key, emptySet()).orEmpty()
    if (tree !in known) prefs.edit().putStringSet(key, known + tree).apply()
}

internal suspend fun findLegacyGalWebTrees(context: Context, gameId: String, current: String): List<String> =
    withContext(Dispatchers.IO) {
        require(gameId.isNotBlank() && gameId.length <= 512)
        val known = context.getSharedPreferences(StatePrefs, 0).getStringSet("legacy/" + gameId, emptySet()).orEmpty()
        val granted = context.contentResolver.persistedUriPermissions.map { it.uri }.filter {
            DocumentsContract.isTreeUri(it) && it.authority in setOf("com.android.externalstorage.documents",
                "com.android.providers.downloads.documents")
        }.map { it.toString() }
        (listOf(current) + known + granted).distinct().filter { tree ->
            val old = legacyOrigin(tree, gameId)
            snapshotsIn(legacySnapshotDir(context, old)).isNotEmpty() || storedEntries(context, old) > 0
        }
    }

internal suspend fun galWebSnapshots(context: Context, lease: GalWebSaveLease): List<File> =
    withContext(Dispatchers.IO) { snapshotsIn(snapshotDir(context, lease.edition)) }

private fun snapshotsIn(directory: File): List<File> =
    directory.listFiles().orEmpty().filter { it.isFile && it.extension == "json" && Edition.matches(it.nameWithoutExtension) }
        .sortedByDescending { it.lastModified() }

internal suspend fun galWebNeedsRecovery(context: Context, lease: GalWebSaveLease, tree: String, gameId: String): Boolean =
    withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(StatePrefs, 0)
        if (prefs.getBoolean("reviewed/" + lease.edition, false)) return@withContext false
        val old = legacyOrigin(tree, gameId)
        val legacy = storedEntries(context, old) > 0 || snapshotsIn(legacySnapshotDir(context, old)).isNotEmpty()
        if (legacy) rememberLegacyTree(context, gameId, tree)
        val previous = prefs.getStringSet("legacy/" + gameId, emptySet()).orEmpty().isNotEmpty()
        (legacy || previous || galWebSnapshots(context, lease).isNotEmpty()) && storedEntries(context, lease.host) == 0
    }

internal fun reviewedGalWebSaves(context: Context, lease: GalWebSaveLease) {
    context.getSharedPreferences(StatePrefs, 0).edit().putBoolean("reviewed/" + lease.edition, true).apply()
}

internal suspend fun recoverLegacyGalWebSave(context: Context, lease: GalWebSaveLease, tree: String, gameId: String) =
    withContext(Dispatchers.IO) {
        val uri = Uri.parse(tree)
        require(uri.scheme == "content" && tree.length <= 4096 && gameId.isNotBlank() && gameId.length <= 512) {
            "请填写旧版授权目录 URI 和原游戏库条目 ID。"
        }
        val old = legacyOrigin(tree, gameId)
        val directory = legacySnapshotDir(context, old)
        val source = snapshotInto(context, old, directory) ?: snapshotsIn(directory).firstOrNull()
        require(source != null) { "这个旧目录和游戏条目没有可读取的内置存档。" }
        restore(context, lease, source)
    }

internal suspend fun restoreGalWebSnapshot(context: Context, lease: GalWebSaveLease, source: File) = withContext(Dispatchers.IO) {
    require(source in snapshotsIn(snapshotDir(context, lease.edition))) { "找不到属于这份发行版的快照。" }
    restore(context, lease, source)
}

private suspend fun restore(context: Context, lease: GalWebSaveLease, source: File) {
    restoreInto(context, lease.host, source, snapshotDir(context, lease.edition))
    reviewedGalWebSaves(context, lease)
}

internal suspend fun galRenpyOriginHasSaves(context: Context, host: String): Boolean {
    require(RenpyHost.matches(host))
    return storedEntries(context, host) > 0
}

internal suspend fun galHtmlOriginHasSaves(context: Context, host: String): Boolean {
    require(HtmlHost.matches(host))
    return storedEntries(context, host) > 0
}

internal suspend fun snapshotGalRenpyOrigin(context: Context, host: String, directory: File): File? =
    snapshotHost(context, RenpyHost, host, directory)

internal suspend fun snapshotGalHtmlOrigin(context: Context, host: String, directory: File): File? =
    snapshotHost(context, HtmlHost, host, directory)

private suspend fun snapshotHost(context: Context, expected: Regex, host: String, directory: File): File? =
    withContext(Dispatchers.IO) {
        require(expected.matches(host) && directory.canonicalFile.toPath().startsWith(context.filesDir.canonicalFile.toPath()))
        snapshotInto(context, host, directory)
    }

internal suspend fun restoreGalRenpyOrigin(context: Context, host: String, source: File, directory: File) =
    restoreHost(context, RenpyHost, host, source, directory)

internal suspend fun restoreGalHtmlOrigin(context: Context, host: String, source: File, directory: File) =
    restoreHost(context, HtmlHost, host, source, directory)

private suspend fun restoreHost(context: Context, expected: Regex, host: String, source: File, directory: File) =
    withContext(Dispatchers.IO) {
        require(expected.matches(host) && directory.canonicalFile.toPath().startsWith(context.filesDir.canonicalFile.toPath()))
        require(source in snapshotsIn(directory) && source.canonicalFile.parentFile == directory.canonicalFile)
        restoreInto(context, host, source, directory)
    }

private suspend fun restoreInto(context: Context, host: String, source: File, directory: File) {
    require(source.length() in 1..MaxSnapshot && fileHash(source) == source.nameWithoutExtension) { "存档快照校验失败。" }
    snapshotInto(context, host, directory)
    withSavePage(context, host) { web ->
        source.bufferedReader(Charsets.US_ASCII).use { reader ->
            val buffer = CharArray(Chunk)
            var received = 0L
            while (true) {
                val n = reader.read(buffer)
                if (n < 0) break
                received += n
                val piece = JSONObject.quote(String(buffer, 0, n))
                check(js(web, "(saveTools.bytes += $piece).length") == received.toString()) { "存档快照传输中断。" }
            }
        }
        js(web, "try { saveTools.restore() } catch(e) { saveTools.state='failed' }")
        check(waitState(web) == "restored") { "恢复未取得写盘回执。现有存档的保护快照已保留。" }
    }
}

private suspend fun storedEntries(context: Context, host: String): Int = withSavePage(context, host) { web ->
    js(web, "saveTools.inspect(false)")
    check(waitState(web) in setOf("empty", "ready")) { "无法读取游戏存储，未修改存档。" }
    js(web, "saveTools.count").toInt()
}

private suspend fun snapshot(context: Context, edition: String, host: String) =
    snapshotInto(context, host, snapshotDir(context, edition))

private suspend fun snapshotInto(context: Context, host: String, directory: File): File? = withSavePage(context, host) { web ->
    js(web, "saveTools.inspect(true)")
    when (waitState(web)) {
        "empty" -> return@withSavePage null
        "ready" -> Unit
        else -> throw IOException("无法完整备份内置存档。支持最多 24 MB、4096 项且不含符号链接。")
    }
    val length = js(web, "saveTools.bytes.length").toInt()
    check(length.toLong() in 1..MaxSnapshot) { "存档快照超出传输范围。" }
    withContext(Dispatchers.IO) {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建快照目录。" }
        val temporary = File.createTempFile(".incoming-", ".tmp", directory)
        try {
            temporary.outputStream().use { output ->
                var offset = 0
                while (offset < length) {
                    val end = minOf(offset + Chunk, length)
                    val value = js(web, "saveTools.bytes.slice($offset,$end)")
                    val part = org.json.JSONTokener(value).nextValue() as? String
                    check(part != null && part.length == end - offset && part.all { it.code <= 127 }) {
                        "存档快照传输不完整或编码不兼容。"
                    }
                    output.write(part.toByteArray(Charsets.US_ASCII))
                    offset = end
                }
                output.fd.sync()
            }
            val target = File(directory, fileHash(temporary) + ".json")
            if (!target.isFile || fileHash(target) != target.nameWithoutExtension) {
                Files.move(temporary.toPath(), target.toPath(), ATOMIC_MOVE)
            }
            target
        } finally { temporary.delete() }
    }
}

private fun fileHash(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

private suspend fun waitState(web: WebView): String {
    while (true) {
        val state = js(web, "saveTools.state").removeSurrounding("\"")
        if (state != "busy" && state != "idle") return state
        delay(45)
    }
}

internal suspend fun js(web: WebView, code: String): String = withContext(Dispatchers.Main.immediate) {
    suspendCancellableCoroutine { result ->
        web.evaluateJavascript(code) { value -> if (result.isActive) result.resume(value ?: "null") }
    }
}

private suspend fun <T> withSavePage(context: Context, host: String, block: suspend (WebView) -> T): T =
    withContext(Dispatchers.Main.immediate) {
        val web = WebView(context.applicationContext)
        val url = "https://$host/save-maintenance"
        try {
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.settings.allowFileAccess = false
            web.settings.allowContentAccess = false
            // Wrap the result: a missing DB is a legitimate null snapshot, unlike a timeout.
            val result = withTimeoutOrNull(60_000L) {
                suspendCancellableCoroutine<Unit> { ready ->
                    web.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                            if (request.method == "GET" && request.isForMainFrame && request.url.toString() == url) {
                                val bridge = if (HtmlHost.matches(host)) GalHtmlSaveBridge else {
                                    val mount = if (RenpyHost.matches(host)) "/home/web_user/.renpy" else "/libsdl/krkrsdl2"
                                    "const kayoSaveMount=" + JSONObject.quote(mount) + ";" + GalWebSaveBridge
                                }
                                val page = "<!doctype html><meta charset=utf-8><script>" + bridge + "</script>"
                                return WebResourceResponse("text/html", "UTF-8", 200, "OK", mapOf(
                                    "Cache-Control" to "no-store",
                                    "Content-Security-Policy" to "default-src 'none'; script-src 'unsafe-inline'; frame-ancestors 'none'",
                                ), ByteArrayInputStream(page.encodeToByteArray()))
                            }
                            return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(byteArrayOf()))
                        }
                        override fun onPageFinished(view: WebView, location: String?) {
                            if (location == url && ready.isActive) ready.resume(Unit)
                        }
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            if (ready.isActive) ready.resumeWithException(IOException("游戏存档服务已中断。"))
                            return true
                        }
                    }
                    web.loadUrl(url)
                }
                check(js(web, "location.origin === " + JSONObject.quote("https://$host") +
                    " && window.saveTools && saveTools.state === 'idle'") == "true") { "游戏存档服务未就绪。" }
                Pair(Unit, withContext(Dispatchers.IO) { block(web) })
            }
            if (result == null) throw IOException("游戏存档操作超时，未取得完成回执。")
            result.second
        } finally { web.destroy() }
    }
