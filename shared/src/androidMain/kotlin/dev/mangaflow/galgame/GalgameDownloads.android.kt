package dev.mangaflow.galgame

import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import dev.mangaflow.data.plugins.JvmScriptNetwork
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.randomUuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException

private const val APK_MIME = "application/vnd.android.package-archive"
private val galAndroidDownloadPath = "${Environment.DIRECTORY_DOWNLOADS}/Kayo/Galgame"
private val downloadHash = Regex("[0-9a-fA-F]{64}")
private val nonPackageMimeTypes = setOf("html", "xhtml+xml", "json", "problem+json")

private val galPackageClient = OkHttpClient.Builder()
    .proxy(Proxy.NO_PROXY)
    .dns(JvmScriptNetwork.PublicDns)
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(45, TimeUnit.SECONDS)
    .followRedirects(false)
    .followSslRedirects(false)
    .build()

internal actual suspend fun downloadGalPackage(
    context: PlatformContext,
    item: GalDirectDownload,
    onPublished: (GalDownloadedFile) -> Unit,
    onProgress: suspend (received: Long, total: Long?) -> Unit,
): GalDownloadedFile = withContext(Dispatchers.IO) {
    val name = item.fileName.trim()
    require(name.toByteArray().size in 1..240 && name != "." && name != ".." &&
        name.none { it == '/' || it == '\\' || it.isISOControl() }
    ) { "游戏下载文件名无效。" }
    val expectedHash = item.sha256?.also {
        require(it.matches(downloadHash)) { "游戏包的 SHA-256 格式无效。" }
    }
    val firstUrl = item.url.toHttpUrlOrNull() ?: error("游戏下载地址无效。")

    try {
        receiveGamePackage(firstUrl, item.webSession) { body ->
            val published = if (Build.VERSION.SDK_INT >= 29 && !item.key.startsWith(ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX)) {
                saveToAndroidDownloads(context, name, expectedHash, body, onProgress)
            } else {
                saveToPrivateDownloads(context, name, expectedHash, body, onProgress)
            }
            published.also(onPublished)
        }
    } catch (failure: IOException) {
        currentCoroutineContext().ensureActive()
        val message = when (failure) {
            is SocketTimeoutException -> "读取游戏包超时，请检查网络并重试。"
            is UnknownHostException -> "无法访问游戏下载服务器，请检查来源或网络。"
            is SSLException -> "无法验证游戏下载服务器的加密连接。"
            else -> "读取游戏包失败，请检查网络或存储空间。"
        }
        throw IOException(message, failure)
    }
}

private suspend fun receiveGamePackage(
    firstUrl: HttpUrl,
    websiteSession: GalWebsiteDownloadSession?,
    receive: suspend (ResponseBody) -> GalDownloadedFile,
): GalDownloadedFile = coroutineScope {
    val inFlight = AtomicReference<Call?>()
    val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            inFlight.get()?.cancel()
        }
    }
    try {
        var url = firstUrl
        var redirects = 0
        var completed: GalDownloadedFile? = null
        while (completed == null) {
            require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
                url.toString().length <= 16_384
            ) { "游戏下载仅支持无内嵌凭据的 HTTPS 地址。" }
            checkGalPackageRequest(url.host, url.port)
            try {
                JvmScriptNetwork.checkPublicHost(url)
            } catch (failure: IllegalArgumentException) {
                throw IllegalArgumentException("游戏下载地址必须指向公开网络。", failure)
            }
            val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
            if (redirects == 0) {
                websiteSession?.headersFor(url.toString())?.forEach { (name, value) -> request.header(name, value) }
            }
            val call = galPackageClient.newCall(request.build())
            inFlight.set(call)
            currentCoroutineContext().ensureActive()

            val response = call.execute()
            try {
                if (response.code in JvmScriptNetwork.REDIRECTS) {
                    require(redirects < 5) { "游戏下载跳转次数过多。" }
                    redirects++
                    url = response.header("Location")?.let(url::resolve)
                        ?: error("游戏下载返回了无效的跳转地址。")
                } else {
                    checkGalPackageResponse(url.host, url.port, response.code, response.header("Retry-After"), response.header("Date"))
                    check(response.header("Content-Range") == null) { "下载来源返回了不完整的文件。" }
                    response.header("Content-Length")?.let {
                        check(it.toLongOrNull()?.let { size -> size in 1L..GAL_PACKAGE_LIMIT } == true) {
                            "文件长度无效或超出 64 GiB 下载上限。"
                        }
                    }
                    val body = requireNotNull(response.body) { "服务器未返回游戏包。" }
                    val contentType = body.contentType()
                    val encoding = response.header("Content-Encoding")
                    check(encoding == null || encoding.equals("identity", ignoreCase = true)) {
                        "服务器返回了不支持的传输编码，请选择游戏包的原始下载地址。"
                    }
                    check(contentType?.subtype !in nonPackageMimeTypes) {
                        "该地址返回的是网页或接口数据，请选择游戏包的直链。"
                    }
                    completed = receive(body)
                }
            } finally {
                response.close()
            }
        }
        checkNotNull(completed)
    } finally {
        cancellation.cancel()
    }
}

@android.annotation.TargetApi(Build.VERSION_CODES.Q)
private suspend fun saveToAndroidDownloads(
    context: PlatformContext,
    name: String,
    expectedHash: String?,
    body: ResponseBody,
    onProgress: suspend (Long, Long?) -> Unit,
): GalDownloadedFile {
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, gameFileMime(name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, galAndroidDownloadPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: error("无法在系统下载目录创建游戏包。")

    var published = false
    try {
        val stream = resolver.openOutputStream(uri, "w") ?: error("无法写入系统下载目录。")
        val info = stream.buffered().use { copyAndCheckGamePackage(body, it, expectedHash, onProgress) }
        val actualName = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
        currentCoroutineContext().ensureActive()
        check(resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
            null, null) == 1) { "系统未能发布已下载的游戏包。" }
        published = true
        return GalDownloadedFile(uri.toString(), actualName, bytes = info.bytes, sha256 = info.sha256,
            sourceChecked = expectedHash != null)
    } finally {
        if (!published) runCatching { resolver.delete(uri, null, null) }
    }
}

private suspend fun saveToPrivateDownloads(
    context: PlatformContext,
    name: String,
    expectedHash: String?,
    body: ResponseBody,
    onProgress: suspend (Long, Long?) -> Unit,
): GalDownloadedFile {
    val parent = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        ?: error("此设备无法提供可下载的存储目录。")
    val directory = File(File(parent, "Galgame"), randomUuid())
    check(directory.mkdirs()) { "无法创建游戏包目录。" }
    val saved = File(directory, name)
    var complete = false
    var part: File? = null
    try {
        val staging = File.createTempFile(".game-", ".part", directory)
        part = staging
        val info = staging.outputStream().buffered().use { copyAndCheckGamePackage(body, it, expectedHash, onProgress) }
        check(staging.length() == info.bytes) { "游戏包下载不完整，请重试。" }
        currentCoroutineContext().ensureActive()
        check(staging.renameTo(saved)) { "无法保存已下载的游戏包。" }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", saved)
        complete = true
        return GalDownloadedFile(uri.toString(), name, bytes = info.bytes, sha256 = info.sha256,
            sourceChecked = expectedHash != null)
    } finally {
        if (!complete) {
            part?.delete()
            saved.delete()
            directory.delete()
        }
    }
}

private suspend fun copyAndCheckGamePackage(
    body: ResponseBody,
    output: OutputStream,
    expectedHash: String?,
    onProgress: suspend (Long, Long?) -> Unit,
): GalPackageInfo {
    val total = body.contentLength().takeIf { it > 0 }
    val digest = MessageDigest.getInstance("SHA-256")
    var received = 0L
    var lastReport = SystemClock.elapsedRealtime()
    onProgress(0L, total)
    body.byteStream().use { input ->
        val buffer = ByteArray(128 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            received += count
            check(received <= GAL_PACKAGE_LIMIT && (total == null || received <= total)) {
                "文件长度无效或超出 64 GiB 下载上限。"
            }
            output.write(buffer, 0, count)
            digest.update(buffer, 0, count)
            val now = SystemClock.elapsedRealtime()
            if (now - lastReport >= 250L) {
                onProgress(received, total)
                lastReport = now
            }
        }
    }
    check(received > 0 && (total == null || received == total)) { "游戏包下载不完整，请重试。" }
    val actual = digest.digest().galCloudHex()
    check(expectedHash == null || actual.equals(expectedHash, ignoreCase = true)) { "游戏包 SHA-256 不匹配，文件已丢弃。" }
    onProgress(received, total ?: received)
    return GalPackageInfo(received, actual)
}

internal actual suspend fun inspectGalDownloadedFile(
    context: PlatformContext,
    file: GalDownloadedFile,
    verifyContent: Boolean,
): GalPackageInfo? = withContext(Dispatchers.IO) {
    val uri = storedGameUri(context, file) ?: return@withContext null
    try {
        val info = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
            val length = descriptor.length
            if (length == 0L) null else GalPackageInfo(length.takeIf { it > 0L })
        } ?: return@withContext null
        if (!verifyContent || file.sha256 == null || file.bytes != null && info.bytes != null && file.bytes != info.bytes) info
        else context.contentResolver.openInputStream(uri)?.use { it.galPackageInfo(file.bytes) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

internal actual fun openGalDownloadedFile(context: PlatformContext, file: GalDownloadedFile): Boolean {
    val uri = approvedDownloadedGalApkUri(context, file) ?: return false
    return startGalPackageInspection(context, uri)
}

internal suspend fun verifyAndroidGalRuntimeApk(
    context: PlatformContext,
    file: GalDownloadedFile,
    expectedHash: String,
): Boolean = withContext(Dispatchers.IO) {
    val uri = approvedDownloadedGalApkUri(context, file) ?: return@withContext false
    try {
        val stream = context.contentResolver.openInputStream(uri) ?: return@withContext false
        val info = stream.use { it.galPackageInfo(file.bytes) }
        info?.sha256.equals(expectedHash, ignoreCase = true)
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

internal fun openAndroidGalRuntimeInstaller(context: PlatformContext, file: GalDownloadedFile, expectedHash: String): Boolean =
    approvedDownloadedGalApkUri(context, file)?.let { startGalPackageInspection(context, it, expectedHash) } == true

internal fun approvedDownloadedGalApkUri(context: PlatformContext, file: GalDownloadedFile): Uri? = runCatching {
    val name = file.fileName
    if (file.nativeId != null || galBinaryPlatform(name) != GalDownloadPlatform.ANDROID ||
        name.any { it == '/' || it == '\\' || it.isISOControl() }) return null
    val uri = storedGameUri(context, file) ?: return null
    if (uri.authority == "media") {
        if (Build.VERSION.SDK_INT < 29 || !isPublishedGalMediaApk(context, uri, name)) return null
    } else {
        val parts = uri.pathSegments
        if (parts.size != 3 || parts[2] != name || UUID.fromString(parts[1]).toString() != parts[1]) return null
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.canonicalFile ?: return null
        val apk = File(File(File(base, "Galgame"), parts[1]), name)
        if (apk.canonicalFile != apk || !apk.isFile || !apk.canRead() || apk.length() <= 0) return null
        if (FileProvider.getUriForFile(context, "${context.packageName}.updates", apk) != uri) return null
    }
    uri
}.getOrNull()

@android.annotation.TargetApi(Build.VERSION_CODES.Q)
private fun isPublishedGalMediaApk(context: PlatformContext, uri: Uri, name: String): Boolean {
    val fields = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH,
        MediaStore.MediaColumns.OWNER_PACKAGE_NAME, MediaStore.MediaColumns.IS_PENDING, MediaStore.MediaColumns.SIZE)
    return context.contentResolver.query(uri, fields, null, null, null)?.use { row ->
        row.moveToFirst() && row.getString(0) == name &&
            row.getString(1)?.trimEnd('/') == galAndroidDownloadPath &&
            row.getString(2) == context.packageName && !row.isNull(3) && row.getInt(3) == 0 && row.getLong(4) > 0
    } == true
}

internal fun storedGameUri(context: PlatformContext, file: GalDownloadedFile): Uri? {
    val uri = Uri.parse(file.location)
    if (uri.scheme != "content" || uri.encodedQuery != null || uri.encodedFragment != null) return null
    val parts = uri.pathSegments
    return uri.takeIf {
        if (uri.authority == "media") {
            parts.size == 3 && (parts[0] == "external_primary" || parts[0] == "external") && parts[1] == "downloads" &&
                parts[2].toLongOrNull()?.let { id -> id > 0L } == true
        } else uri.authority == "${context.packageName}.updates" && parts.firstOrNull() == "galgame_packages"
    }
}

private fun gameFileMime(name: String): String = when (val extension = name.substringAfterLast('.', "").lowercase()) {
    "apk" -> APK_MIME
    "zip" -> "application/zip"
    "7z" -> "application/x-7z-compressed"
    "rar" -> "application/vnd.rar"
    else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
}
