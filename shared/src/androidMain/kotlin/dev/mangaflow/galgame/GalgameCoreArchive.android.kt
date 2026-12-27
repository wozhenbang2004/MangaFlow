package dev.mangaflow.galgame

import android.os.SystemClock
import android.system.Os
import dev.mangaflow.platform.PlatformContext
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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

// Each caller supplies the digest from the app's catalogue, never from a redirect or a game.
private val archiveLocks = mutableMapOf<String, Mutex>()
private val coreClient = OkHttpClient.Builder()
    .followRedirects(false)
    .followSslRedirects(false)
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(45, TimeUnit.SECONDS)
    .build()
private val githubAssetHosts = setOf("api.github.com", "release-assets.githubusercontent.com",
    "objects.githubusercontent.com", "github-releases.githubusercontent.com")
private val demoHost = setOf("raw.githubusercontent.com")
private val renpyHosts = setOf("www.renpy.org", "renpy.org")
private val digestPattern = Regex("[a-f0-9]{64}")

internal const val GAL_RENPY_WEB_LIMIT = 100L * 1024 * 1024
internal const val GAL_RENPY_SDK_LIMIT = 250L * 1024 * 1024
internal class GalCoreOffline : IllegalStateException("未联网，本机缺少通过校验的运行组件。联网后可手动重试。")

// This lightweight inventory runs for a whole page of games, often sharing a release.
// Only the launch/setup path can certify the contents of each archive by its digest.
internal fun countGalRenpyArchives(context: PlatformContext, release: GalRenpyRelease): Int {
    val root = File(context.noBackupFilesDir, "galgame-core-archives")
    fun present(hash: String, limit: Long): Int {
        val file = File(root, "$hash.zip")
        return if (file.isFile && file.length() in 1L..limit) 1 else 0
    }
    return present(release.webSha256, GAL_RENPY_WEB_LIMIT) + present(release.sdkSha256, GAL_RENPY_SDK_LIMIT)
}

internal suspend fun verifiedGalUpstreamArchive(
    context: PlatformContext,
    url: String,
    sha256: String,
    maximumBytes: Long,
    onProgress: (Float?) -> Unit,
): File = withContext(Dispatchers.IO) {
    val origin = url.toHttpUrl()
    val hosts = when {
        origin.host == "api.github.com" && origin.encodedPath.matches(Regex("/repos/krkrsdl2/krkrsdl2/releases/assets/[0-9]+")) ->
            githubAssetHosts
        origin.host == "www.renpy.org" && origin.encodedPath.startsWith("/dl/") -> renpyHosts
        origin.host == "raw.githubusercontent.com" && origin.encodedPath.matches(
            Regex("/krkrsdl2/krkrsdl2-web-demo/[a-f0-9]{40}/(index\\.html|krkrsdl2\\.(js|wasm))"),
        ) -> demoHost
        else -> error("未登记的运行核心来源。")
    }
    require(validArtifactAddress(origin, hosts) && origin.query == null && origin.fragment == null &&
        digestPattern.matches(sha256) && maximumBytes > 0) { "核心制品信息无效。" }
    val lock = synchronized(archiveLocks) { archiveLocks.getOrPut(sha256) { Mutex() } }
    lock.withLock {
        val root = File(context.noBackupFilesDir, "galgame-core-archives")
        check(root.isDirectory || root.mkdirs() || root.isDirectory) { "无法创建核心下载目录。" }
        val extension = if (hosts == demoHost) "bin" else "zip"
        val cache = File(root, "$sha256.$extension")
        val verified = try {
            cache.isFile && cache.length() in 1L..maximumBytes &&
                cache.inputStream().buffered().use { galCoreSha256(it) } == sha256
        } catch (_: IOException) {
            false
        }
        if (verified) {
            onProgress(1f)
            return@withLock cache
        }
        if (galOffline(context)) throw GalCoreOffline()
        // A process kill can leave this unpublished part. The same digest is serialized.
        val staging = File(root, "$sha256.part")
        try {
            onProgress(null)
            downloadGalCoreArchive(origin, hosts, staging, sha256, maximumBytes, onProgress)
            currentCoroutineContext().ensureActive()
            Os.rename(staging.path, cache.path)
            onProgress(1f)
            cache
        } finally {
            staging.delete()
        }
    }
}

private fun validArtifactAddress(url: HttpUrl, hosts: Set<String>): Boolean =
    url.isHttps && url.port == 443 && url.host in hosts && url.username.isEmpty() && url.password.isEmpty()

private suspend fun downloadGalCoreArchive(
    origin: HttpUrl,
    hosts: Set<String>,
    staging: File,
    sha256: String,
    maximumBytes: Long,
    progress: (Float?) -> Unit,
) {
    var address = origin
    repeat(6) {
        currentCoroutineContext().ensureActive()
        check(validArtifactAddress(address, hosts)) { "运行核心下载跳转到了未登记的地址。" }
        val call = coreClient.newCall(Request.Builder().url(address)
            .header("Accept", "application/octet-stream").build())
        val redirect: HttpUrl? = coroutineScope {
            val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { call.cancel() }
            }
            try {
                call.execute().use { response ->
                    if (response.code in listOf(301, 302, 303, 307, 308)) {
                        response.header("Location")?.let(address::resolve) ?: error("运行核心下载缺少有效跳转地址。")
                    } else {
                        check(response.code == 200 && response.header("Content-Range") == null) {
                            "无法取得完整的核心（HTTP ${response.code}）。"
                        }
                        receiveArchive(response.body, staging, sha256, maximumBytes, progress)
                        null
                    }
                }
            } catch (failure: IOException) {
                currentCoroutineContext().ensureActive()
                throw failure
            } finally {
                cancellation.cancel()
            }
        }
        if (redirect == null) return
        address = redirect
    }
    error("运行核心下载跳转次数过多。")
}

private suspend fun receiveArchive(
    body: ResponseBody, staging: File, expected: String, limit: Long, progress: (Float?) -> Unit,
) {
    val total = body.contentLength().takeIf { it >= 0 }
    check(total == null || total in 1..limit) { "核心包大小与目录不符。" }
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var received = 0L
    var lastUpdate = 0L
    FileOutputStream(staging).use { output ->
        val input = body.byteStream()
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            received += count
            check(received <= limit) { "核心包超过预期大小。" }
            output.write(buffer, 0, count)
            digest.update(buffer, 0, count)
            val now = SystemClock.elapsedRealtime()
            if (total != null && now - lastUpdate >= 160L) {
                progress((received.toDouble() / total).toFloat().coerceIn(0f, .999f))
                lastUpdate = now
            }
        }
        check(received > 0 && (total == null || total == received) && digest.digest().galCoreHex() == expected) {
            "下载的核心未通过 SHA-256 校验，请重试。"
        }
        output.fd.sync()
    }
}

internal suspend fun galCoreSha256(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
    }
    return digest.digest().galCoreHex()
}

private fun ByteArray.galCoreHex(): String = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
