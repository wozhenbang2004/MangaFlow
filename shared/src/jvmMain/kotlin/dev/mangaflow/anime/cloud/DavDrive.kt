package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.NetworkResponse
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.randomUuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

internal fun davCapabilities(copy: Boolean, quota: Boolean, remoteImport: Boolean = false): Set<CloudCapability> = buildSet {
    add(CloudCapability.LIST)
    add(CloudCapability.ORIGINAL)
    add(CloudCapability.DOWNLOAD)
    add(CloudCapability.SUBTITLE)
    if (copy) add(CloudCapability.COPY)
    if (quota) add(CloudCapability.QUOTA)
    if (remoteImport) add(CloudCapability.REMOTE_IMPORT)
}

/**
 * OpenList exposes the same RFC 4918 collection under /dav. Keep its GET address
 * stable. A CDN Location is valid for one read and must never replace the DAV path.
 */
internal class DavDrive(
    private val context: PlatformContext,
    private val account: CloudAccount,
    override val capabilities: Set<CloudCapability>,
    private val checkActive: () -> Unit = {},
    private val authorization: () -> String?,
) : CloudCopyProvider, CloudStreamImportProvider, DriveBookProvider {
    private val endpoint = account.endpoint.toHttpUrl()

    private fun address(path: String, folder: Boolean): HttpUrl {
        require(path == davPath(path) && path.underRoot(account.root)) { "该路径不在授权目录中。" }
        return endpoint.newBuilder().apply {
            path.split('/').filter(String::isNotEmpty).forEach { addPathSegment(it) }
            if (folder) addPathSegment("")
        }.build()
    }

    private fun checkFile(file: CloudFile) {
        require(file.accountId == account.id && !file.directory) { "该文件不属于当前网盘账号。" }
    }

    private suspend fun <T> exchange(block: suspend DavRequest.() -> T): T = withContext(Dispatchers.IO) {
        val route = DownloadRoutingStore.get(context).snapshot(DownloadCategory.WEBDAV)
        val request = DavRequest(account.id, endpoint, authorization(), NetworkClient(
            route = route, acceptCompression = false, publicMediaOnly = true,
        ))
        try { request.block() } finally { request.close() }
    }

    suspend fun connect(): Set<CloudCapability> = exchange {
        val root = address(account.root, true)
        val listing = inspect(root, account.root)
        check(listing.item.directory) { "请选择网盘目录。" }
        val quota = listing.children.available != null || listing.children.used != null
        val destination = account.importDir.ifEmpty { account.root }
        val target = address(destination, true)
        if (destination != account.root) {
            check(inspect(target, destination).item.directory) { "转存目标必须是已有目录。" }
        }
        val allowed = allowedMethods(target)
        val copy = "COPY" in allowed
        require(!account.autoImport || copy) { "当前网盘没有声明 COPY 能力，请关闭自动转存。" }
        davCapabilities(copy, quota, account.username.isNotBlank() && account.importDir.isNotBlank() &&
            "PUT" in allowed && "MOVE" in allowed)
    }

    private fun DavRequest.importer(): DavImport {
        require(CloudCapability.REMOTE_IMPORT in capabilities && headers.isNotEmpty() &&
            account.importDir.isNotBlank()) { "请授权支持 PUT 和 MOVE 的网盘并保存转存目录" }
        return DavImport(context, account, this, this@DavDrive::address, checkActive) {
            if (headers != davHeaders(this@DavDrive.authorization())) throw DriveAuthRequired()
        }
    }

    override suspend fun inspectRemote(url: String) = exchange { importer().preview(url) }
    // PUT starts only after the caller has journaled the returned local task.
    override suspend fun startRemote(media: RemoteMedia, beforeWrite: () -> Unit) =
        exchange { importer().prepare(media) }
    override suspend fun uploadRemote(task: RemoteImportTask, media: RemoteMedia, progress: (Double) -> Unit) =
        exchange { importer().upload(task, media, progress) }
    override suspend fun pollRemote(task: RemoteImportTask) = exchange { importer().finish(task) }

    override suspend fun list(path: String): CloudDirectory = exchange {
        val folder = davPath(path)
        val listing = inspect(address(folder, true), folder, includeChildren = true)
        check(listing.item.directory) { "请选择网盘目录。" }
        listing.children
    }

    override fun currentRegistration(): Boolean = try {
        checkActive()
        true
    } catch (_: DriveAuthRequired) { false }

    override suspend fun readBook(file: CloudFile, route: DownloadRouteSnapshot, target: StorageFile) {
        checkActive()
        checkFile(file)
        val origin = address(file.path, false)
        val request = DavRequest(account.id, endpoint, authorization(), NetworkClient(
            route = route, acceptCompression = false, publicMediaOnly = true,
        ))
        try {
            request.transferBook(origin, file, target, checkActive)
        } finally {
            request.close()
        }
    }

    override suspend fun subtitle(file: CloudFile): MediaAccessSession = withContext(Dispatchers.IO) {
        checkFile(file)
        require(file.isSubtitle) { "不支持此字幕格式。" }
        MediaAccessSession(file, address(file.path, false).toString(), davHeaders(authorization()), false)
    }

    override suspend fun open(file: CloudFile): MediaAccessSession = exchange {
        checkFile(file)
        require(file.isVideo) { "请选择视频文件。" }
        val url = address(file.path, false)
        val current = currentFile(url, file)
        original(url, current, headers, requireLength = account.kind == CloudKind.OPENLIST)
    }

    // A process can exit between COPY and writing its local receipt. ETags are scoped
    // to a URI. Never equate two distinct files merely by name, ETag or length.
    override suspend fun sameContent(file: CloudFile, target: CloudFile): Boolean = exchange {
        checkFile(file)
        checkFile(target)
        if (file.size == null || file.size != target.size || file.version.isBlank() || target.version.isBlank())
            return@exchange false
        val original = digests(address(file.path, false), file)
        if (original.isEmpty()) return@exchange false
        val saved = digests(address(target.path, false), target)
        val comparable = original.keys intersect saved.keys
        comparable.isNotEmpty() && comparable.all { original[it] == saved[it] }
    }

    override suspend fun copy(file: CloudFile, directory: String): CloudFile = exchange {
        checkFile(file)
        require(file.isVideo || file.isSubtitle) { "仅支持转存视频和字幕。" }
        check(CloudCapability.COPY in capabilities) { "当前网盘未声明 COPY 能力。" }
        val folder = davPath(directory)
        require(folder == account.importDir) { "请选择账号设置中已授权的转存目录。" }
        val source = address(file.path, false)
        val original = currentFile(source, file)
        val path = folder.trimEnd('/') + "/" + file.name
        if (file.path == path) return@exchange original
        val target = address(path, false)
        // Authorization or the approved destination may have changed during PROPFIND.
        if (headers != davHeaders(this@DavDrive.authorization())) throw DriveAuthRequired()
        copyTo(source, target)
        val saved = inspect(target, path).item
        check(!saved.directory && (original.size == null || original.size == saved.size)) {
            "已发出转存请求，但目标文件尚未就绪。"
        }
        saved
    }
}

private fun davHeaders(authorization: String?) =
    if (authorization == null) emptyMap() else mapOf("Authorization" to authorization)

private val CONTENT_RANGE = Regex("""bytes\s+1-1/(\d+)""", RegexOption.IGNORE_CASE)
private val backoff = ConcurrentHashMap<String, Long>()

internal class DavRequest(
    private val accountId: String,
    private val endpoint: HttpUrl,
    authorization: String?,
    internal val client: NetworkClient,
    private val agent: String = "MangaFlow-WebDAV",
) {
    val headers = davHeaders(authorization)
    fun close() = client.close()

    internal fun request(url: HttpUrl) = Request.Builder().url(url.toString())
        .header("User-Agent", agent)
        .header("Accept-Encoding", "identity")
        .header("Cache-Control", "no-store").apply {
            if (url.isHttps && url.host == endpoint.host && url.port == endpoint.port) {
                this@DavRequest.headers.forEach { (name, value) -> header(name, value) }
            }
        }

    internal suspend fun send(request: Request, sample: Boolean = false): NetworkResponse {
        val retry = backoff[endpoint.host]
        check(retry == null || monotonicTimeMillis() >= retry) { "网盘请求过于频繁，请稍后重试。" }
        if (retry != null) backoff.remove(endpoint.host, retry)
        val response = try {
            if (sample) client.readPrefix(request, 2, 15_000) { it.code == 200 || it.code == 206 }
                ?: error("网盘读取超时。")
            else client.execute(request)
        } catch (cancel: CancellationException) { throw cancel }
        catch (route: DownloadRouteException) { throw route }
        catch (_: Exception) { error("网盘连接失败，请检查网络、HTTPS 证书和地址。") }
        checkBackoff(response)
        return response
    }

    internal fun checkBackoff(response: NetworkResponse) {
        if (response.code == 429 || response.code == 503) {
            val wait = (retryAfterMillis(response.header("Retry-After")) ?: 60_000L).coerceIn(1_000L, 86_400_000L)
            backoff.merge(endpoint.host, monotonicTimeMillis() + wait) { old, next -> maxOf(old, next) }
            fail(response.code)
        }
    }

    suspend fun inspect(url: HttpUrl, path: String, includeChildren: Boolean = false): DavListing =
        inspectIfPresent(url, path, includeChildren) ?: fail(404)

    suspend fun inspectIfPresent(url: HttpUrl, path: String, includeChildren: Boolean = false): DavListing? {
        val body = RequestBody(DAV_PROPERTIES.encodeToByteArray(), "application/xml; charset=utf-8")
        val reply = send(request(url).method("PROPFIND", body)
            .header("Depth", if (includeChildren) "1" else "0").build())
        if (reply.code == 404) return null
        if (reply.code != 207) fail(reply.code)
        return try { davListing(reply.bytes, accountId, url, path) }
        catch (_: Exception) { error("无法读取网盘目录，请确认 WebDAV 地址和访问权限。") }
    }

    suspend fun currentFile(url: HttpUrl, file: CloudFile): CloudFile {
        val actual = inspect(url, file.path).item
        check(!actual.directory && (file.version.isEmpty() || file.version == actual.version) &&
            (file.size == null || actual.size == null || file.size == actual.size)) {
            "文件已更新，请刷新网盘来源后重新选择。"
        }
        return actual
    }

    suspend fun allowedMethods(target: HttpUrl): Set<String> {
        val result = send(request(target).method("OPTIONS", null).build())
        if (!result.isSuccessful) return emptySet()
        return result.header("Allow")?.split(',').orEmpty().mapTo(mutableSetOf()) { it.trim().uppercase() }
    }

    suspend fun copyTo(source: HttpUrl, target: HttpUrl) {
        val reply = send(request(source).method("COPY", null)
            .header("Destination", target.toString()).header("Overwrite", "F").build())
        if (reply.code != 201) fail(reply.code)
    }

    // RFC 9530 Repr-Digest covers the complete representation even for a 206.
    // Content-Digest would describe just the one-byte sample, so it is not used.
    suspend fun digests(url: HttpUrl, file: CloudFile): Map<String, String> {
        currentFile(url, file)
        val response = sample(url, wantDigest = true)
        val length = if (response.code == 206)
            CONTENT_RANGE.matchEntire(response.header("Content-Range").orEmpty())?.groupValues?.get(1)?.toLongOrNull()
        else response.header("Content-Length")?.toLongOrNull()
        if (length != file.size || response.header("Content-Encoding")?.equals("identity", true) == false)
            return emptyMap()
        val results = mutableMapOf<String, String>()
        for (part in response.header("Repr-Digest").orEmpty().split(',')) {
            val kind = part.substringBefore('=').trim()
            val lengthBytes = when (kind) { "sha-256" -> 32; "sha-512" -> 64; else -> continue }
            val encoded = part.substringAfter('=').trim()
            if (!encoded.startsWith(':') || !encoded.endsWith(':') || kind in results) return emptyMap()
            val value = encoded.removeSurrounding(":")
            val bytes = runCatching { Base64.getDecoder().decode(value) }.getOrNull() ?: return emptyMap()
            if (bytes.size != lengthBytes) return emptyMap()
            results[kind] = value
        }
        return results
    }

    suspend fun original(url: HttpUrl, current: CloudFile, mediaHeaders: Map<String, String>,
        requireLength: Boolean = false): MediaAccessSession {
        val sample = sample(url)
        val type = sample.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
        check(type == null || !type.startsWith("text/") && type != "application/json" &&
            "mpegurl" !in type && type != "application/dash+xml") { "网盘未返回原文件，请重新授权或换用其他资源。" }
        check(sample.header("Content-Encoding")?.equals("identity", true) != false) {
            "网盘改变了原文件的传输编码，无法确认原画。"
        }
        val seekable = sample.code == 206
        val size = if (seekable) {
            val total = CONTENT_RANGE.matchEntire(sample.header("Content-Range").orEmpty())?.groupValues?.get(1)?.toLongOrNull()
            check(total != null && total > 1 && sample.bytes.size == 1 &&
                sample.header("Content-Length")?.let { it == "1" } != false) {
                "网盘返回的文件区间不正确，请更换来源。"
            }
            total
        } else sample.header("Content-Length")?.toLongOrNull()
        if (requireLength) check(size != null && size == current.size) {
            "无法核对原文件长度，请检查 OpenList 是否启用了原文件读取"
        }
        check(sample.bytes.isNotEmpty() && (size == null || current.size == null || size == current.size)) {
            "网盘原文件长度已改变，请刷新目录。"
        }
        // Without a version validator, prior bytes cannot safely be reused on a later open.
        val version = current.version.ifBlank {
            sample.header("ETag") ?: sample.header("Last-Modified").orEmpty()
        }
        return MediaAccessSession(current.copy(size = size ?: current.size, version = version.ifBlank { randomUuid() }),
            url.toString(), mediaHeaders, seekable, versioned = version.isNotBlank())
    }

    suspend fun sample(origin: HttpUrl, wantDigest: Boolean = false): NetworkResponse {
        var current = origin
        var useRange = true
        repeat(6) {
            // A nonzero offset distinguishes real random access from a header-only advertisement.
            val range = request(current)
            if (useRange) range.header("Range", "bytes=1-1")
            if (wantDigest) range.header("Want-Repr-Digest", "sha-256=10, sha-512=9")
            val response = send(range.get().build(), sample = true)
            when (response.code) {
                200 -> return response
                206 -> if (useRange) return response else fail(response.code)
                // A server may reject Range outright while allowing a complete download.
                416 -> if (useRange) useRange = false else fail(response.code)
                301, 302, 303, 307, 308 -> {
                    val next = response.header("Location")?.let(current::resolve)
                    require(next != null && next.isHttps) { "网盘原文件跳转地址无效。" }
                    current = animeMediaUrl(next.toString()).toString().toHttpUrl()
                }
                else -> fail(response.code)
            }
        }
        error("网盘原文件跳转次数过多。")
    }

    internal fun fail(code: Int): Nothing {
        if (code == 401) throw DriveAuthRequired()
        error(when (code) {
            in 300..399 -> "请填写重定向后的 WebDAV HTTPS 地址。"
            403 -> "账号无权访问此文件或执行该操作，请检查网盘权限。"
            404, 410 -> "文件或目录已失效，请刷新网盘来源。"
            405, 501 -> "服务器不支持此 WebDAV 操作。"
            409 -> "请检查网盘目标目录是否存在。"
            412 -> "转存目录已有同名文件，未覆盖。"
            423 -> "网盘文件正在使用中，请稍后重试。"
            429, 503 -> "网盘请求受限，请稍后重试。"
            507 -> "网盘剩余空间不足。"
            else -> "网盘请求未完成（HTTP $code）。"
        })
    }
}
