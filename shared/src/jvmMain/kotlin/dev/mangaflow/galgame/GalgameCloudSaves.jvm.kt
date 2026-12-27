package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.parser.Parser
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.checkedActive
import dev.mangaflow.net.identity
import dev.mangaflow.net.platformHttpClient
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.storage.cacheDirectory
import dev.mangaflow.platform.storage.dataDirectory
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.WebDavBackupStore
import dev.mangaflow.storage.WebDavBackupConfig
import dev.mangaflow.storage.WebDavTransferSnapshot
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import java.io.ByteArrayOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val GAL_CLOUD_LIST_BYTES = 2L * 1024 * 1024
// Match the local 2 GiB payload limit with room for the portable ZIP record overhead.
private const val GAL_CLOUD_ARCHIVE_BYTES = 2L * 1024 * 1024 * 1024 + 64L * 1024 * 1024
private val galCloudVersionPattern = Regex("([1-9][0-9]{9,14})-[a-f0-9]{32}-([a-f0-9]{64})\\.zip")
private val webDavStatusSeparator = Regex("\\s+")

internal actual suspend fun listGalCloudSaves(context: PlatformContext, pairing: String): GalCloudSaveListing =
    withGalCloudDav(context, pairing) { dav ->
        dav.listVersions()
    }

internal actual suspend fun uploadGalCloudSave(
    context: PlatformContext, game: GalGame, destination: WebDavBackupConfig, pairing: String,
) = withGalCloudDav(context, pairing, destination) { dav ->
    // Bind credentials and routing before the potentially long local copy. Never capture a
    // replacement account after packing the user's files.
    val review = dav.requireUploadReview()
    val backup = createGalSaveBackup(context, game, reviewed = review.current)
    dav.checkConnection()
    withGalCloudTemp(context) { file ->
        val digest = MessageDigest.getInstance("SHA-256")
        val backups = galCloudLocalSnapshots(context, game.id)
        val output = BoundedGalCloudOutput(DigestOutputStream(Files.newOutputStream(file), digest))
        output.use { writeGalSaveArchive(it, backups, backup.id, game.title, cloudPairing = pairing) }
        val version = "${wallTimeMillis()}-${randomUuid().replace("-", "").lowercase()}-${digest.digest().galCloudHex()}.zip"
        check(galCloudVersionPattern.matches(version)) { "无法生成存档版本。" }
        dav.uploadVersion(version, file) {
            if (readGalSaveContents(context, game) != review.current)
                throw GalCloudRequestFailure("存档已在打包后变化。本机备份已保留，未上传，请重新核对。")
        }
    }
}

internal actual suspend fun importGalCloudSave(
    context: PlatformContext, game: GalGame, listing: GalCloudSaveListing, version: GalCloudSaveVersion, pairing: String,
): GalSaveBackup = withGalCloudDav(context, pairing) { dav ->
    check(dav.connectionIdentity() == listing.connection && version in listing.versions &&
        version.localKey == dav.versionKey(version.name)) {
        "WebDAV 连接或配对码已更改，请重新读取云端版本。"
    }
    val match = checkNotNull(galCloudVersionPattern.matchEntire(version.name)) { "无法识别存档版本。" }
    withGalCloudTemp(context) { file ->
        val digest = MessageDigest.getInstance("SHA-256")
        DigestOutputStream(Files.newOutputStream(file), digest).use { output ->
            dav.downloadVersion(version, output)
        }
        check(digest.digest().galCloudHex() == match.groupValues[2]) { "云端存档校验失败，请换一个版本。" }
        dav.checkConnection()
        val backups = galCloudLocalSnapshots(context, game.id)
        Files.newInputStream(file).use {
            readGalSaveArchive(it, backups, expectedCloudPairing = pairing, cloudVersionKey = version.localKey,
                beforePublish = dav::checkConnection).also { dav.published() }
        }
    }
}

private fun galCloudLocalSnapshots(context: PlatformContext, gameId: String) =
    GalSaveSnapshots(Paths.get(dataDirectory(context).path).toRealPath(), gameId)

private suspend fun <T> withGalCloudTemp(context: PlatformContext, operation: suspend (Path) -> T): T {
    val file = Files.createTempFile(Paths.get(cacheDirectory(context).path), "kayo-cloud-save-", ".zip")
    try {
        return operation(file)
    } finally {
        runCatching { Files.deleteIfExists(file) }
    }
}

private suspend fun <T> withGalCloudDav(
    context: PlatformContext, pairing: String, destination: WebDavBackupConfig? = null, operation: suspend (GalCloudDav) -> T,
): T = withContext(Dispatchers.IO) {
    require(normalizedGalCloudPairing(pairing) == pairing) { "存档配对码无效。" }
    val routes = DownloadRoutingStore.get(context)
    val store = WebDavBackupStore.get(context)
    val owner = checkNotNull(currentCoroutineContext()[GalCloudTransfer]) { "请重新确认传输目标。" }
    check(routes.snapshot(DownloadCategory.WEBDAV) == owner.route) { "WebDAV 线路已更改，请刷新后重试。" }
    val snapshot = store.captureTransfer(owner.route, owner.revision)
    if (destination != null) check(snapshot.config.endpoint == destination.endpoint &&
        snapshot.config.username == destination.username && snapshot.config.remotePath == destination.remotePath) {
        "WebDAV 连接已更改，请重新读取。"
    }
    val client = platformHttpClient(http1Only = false, route = snapshot.route.checkedActive(), observeRelayTraffic = true,
        publicMediaOnly = false) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 20_000
            socketTimeoutMillis = 45_000
            requestTimeoutMillis = 30L * 60_000
        }
    }
    try {
        val dav = GalCloudDav(context, store, routes, snapshot, owner, pairing, client)
        dav.checkConnection()
        operation(dav)
    } finally {
        client.close()
    }
}

private class GalCloudDav(
    context: PlatformContext,
    private val store: WebDavBackupStore,
    private val routes: DownloadRoutingStore,
    private val snapshot: WebDavTransferSnapshot,
    private val owner: GalCloudTransfer,
    private val pairing: String,
    private val client: HttpClient,
) {
    private val base = checkNotNull(snapshot.config.endpoint.toHttpUrlOrNull()) { "WebDAV 地址无效。" }.also {
        check(it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null) {
            "WebDAV 需要不含账号密码或参数的 HTTPS 地址。"
        }
    }
    private val segments = snapshot.config.galCollectionSegments(pairing)
    private val authorization = (snapshot.config.username + ":" + snapshot.password)
        .takeIf { snapshot.config.username.isNotEmpty() || snapshot.password.isNotEmpty() }
        ?.let { "Basic " + Base64.getEncoder().encodeToString(it.encodeToByteArray()) }

    fun connectionIdentity(): String = sha256(listOf(snapshot.config.endpoint, snapshot.config.username,
        snapshot.config.remotePath, snapshot.password, snapshot.route.identity(), pairing)
        .joinToString("") { "${it.length}:$it" }.encodeToByteArray()).galCloudHex()

    // Disk receipts use a separate, non-secret namespace. A password rotation
    // or route change invalidates in-flight requests but not imported backups.
    private val collectionKey = snapshot.config.galCollectionKey(pairing)
    private val journal = GalCloudJournal(context, collectionKey)

    fun versionKey(name: String): String = sha256("$collectionKey/$name".encodeToByteArray()).galCloudHex()

    fun published() { owner.publication.value = GalCloudPublication.ACCEPTED }

    fun checkConnection() {
        store.checkCompanionConnection(snapshot)
        check(routes.snapshot(DownloadCategory.WEBDAV) == snapshot.route) { "WebDAV 线路已更改，请刷新后重试。" }
        snapshot.route.checkedActive()
    }

    fun requireUploadReview(): GalUploadReview {
        journal.requireCurrent(owner.acknowledged)
        return owner.review ?: throw GalCloudRequestFailure("上传前请重新核对本机存档。")
    }

    suspend fun listVersions(): GalCloudSaveListing {
        // A broken local journal blocks publication, never a read-only rescue.
        val pending = try { journal.read() } catch (_: GalCloudRequestFailure) { null }
        val collection = target(segments, collection = true)
        var matches = 0
        var mismatch = false
        var partial = false
        val rows: List<GalCloudSaveVersion> = request(collection, HttpMethod("PROPFIND"), galCloudListBody, depth = 1) { response ->
            if (response.status.value == 404) return@request emptyList()
            requireStatus(response, setOf(207))
            val output = ByteArrayOutputStream()
            response.copyGalCloudBody(output, GAL_CLOUD_LIST_BYTES)
            readGalCloudListing(output.toByteArray().decodeToString(throwOnInvalidSequence = true), pairing, ::versionKey,
                onDeniedChild = { partial = true }) { href, name, size ->
                // Inspect the complete response before trimming to the most recent 50.
                // An unrelated href, absent length or empty directory proves nothing.
                if (pending != null && name.startsWith("${pending.startedAt}-") && versionKey(name) == pending.versionKey) {
                    if (size == pending.bytes && collection.resolve(href)?.toString() == target(segments + name).toString())
                        matches++
                    else mismatch = true
                }
            }
        }
        currentCoroutineContext().ensureActive()
        checkConnection()
        val matched = !partial && matches == 1 && !mismatch
        if (pending != null && matched) {
            // Even if the marker cannot be cleared, leave the list available for
            // importing a backup. The panel independently reloads the disk guard.
            try { journal.confirm(pending) } catch (_: GalCloudRequestFailure) { /* Still pending. */ }
        }
        return GalCloudSaveListing(rows, connectionIdentity(), pending.takeUnless { partial }, matched, partial)
    }

    suspend fun uploadVersion(name: String, source: Path, recheckSource: suspend () -> Unit) {
        requireUploadReview()
        for (depth in segments.indices) {
            request(target(segments.take(depth + 1), collection = true), HttpMethod("MKCOL")) { response ->
                requireStatus(response, setOf(201, 405))
            }
        }
        val size = Files.size(source)
        check(size in 1..GAL_CLOUD_ARCHIVE_BYTES) { "存档 ZIP 为空或超过同步上限。" }
        recheckSource()
        checkConnection()
        val pending = GalPendingUpload(versionKey(name), name.substringBefore('-').toLong(), size)
        journal.send(owner, pending) {
            request(target(segments + name), HttpMethod.Put, GalCloudArchiveBody(source, size), immutable = true) { response ->
                // A timeout can hide a completed write. A failed If-None-Match
                // can also mean that a transport replay followed a lost response.
                val code = response.status.value
                if (code in 300..499 && code != 408 && code != 412 || code == 507)
                    owner.publication.value = GalCloudPublication.NONE
                requireStatus(response, setOf(200, 201, 204))
                published()
            }
        }
    }

    suspend fun downloadVersion(version: GalCloudSaveVersion, output: OutputStream) {
        request(target(segments + version.name), HttpMethod.Get) { response ->
            requireStatus(response, setOf(200))
            val size = response.copyGalCloudBody(output, version.size ?: GAL_CLOUD_ARCHIVE_BYTES)
            if (size <= 0 || version.size != null && version.size != size) {
                throw GalCloudRequestFailure("云端存档大小发生变化，请刷新版本列表。")
            }
        }
    }

    private fun target(parts: List<String>, collection: Boolean = false): HttpUrl = base.newBuilder().apply {
        parts.forEach { addPathSegment(it) }
        if (collection) addPathSegment("")
    }.build()

    private suspend fun <T> request(
        address: HttpUrl, verb: HttpMethod, body: OutgoingContent? = null, depth: Int? = null,
        immutable: Boolean = false, consume: suspend (HttpResponse) -> T,
    ): T {
        checkConnection()
        galCloudLimits[owner.revision]?.let { pause ->
            throw GalCloudRequestFailure("WebDAV 已暂缓请求。", retryWindow = pause)
        }
        if (immutable) owner.publication.value = GalCloudPublication.UNCERTAIN
        val result = try {
            client.prepareRequest(address.toString()) {
                method = verb
                header("User-Agent", "MangaFlow-WebDAV")
                header("Cache-Control", "no-store")
                header("Accept-Encoding", "identity")
                authorization?.let { header("Authorization", it) }
                if (verb != HttpMethod.Put && verb != HttpMethod.Get) timeout { requestTimeoutMillis = 60_000 }
                depth?.let {
                    header("Depth", it.toString())
                    header("Accept", "application/xml, text/xml")
                }
                if (immutable) header("If-None-Match", "*")
                body?.let { setBody(it) }
            }.execute { response -> consume(response) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: GalCloudRequestFailure) {
            galCloudLimits.record(owner.revision, failure.retryWindow)
            throw failure
        } catch (failure: DownloadRouteException) {
            throw failure
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            val connection = failure.galConnectionFailure()
            val reason = if (connection) failure.galNetworkHint() ?: "连接未完成，请检查网络和线路。"
                else "存档传输失败，请检查服务器响应和本机存储空间。"
            throw GalCloudRequestFailure("WebDAV $reason", connectionIssue = connection)
        }
        checkConnection()
        return result
    }
}

private fun requireStatus(response: HttpResponse, accepted: Set<Int>) {
    val code = response.status.value
    if (code !in accepted) throw GalCloudRequestFailure(when (code) {
        301, 302, 303, 307, 308 -> "WebDAV 地址发生跳转，请在设置里填写最终 HTTPS 地址。"
        401 -> "WebDAV 拒绝了当前凭据（HTTP 401），请在设置中核对账号和密码。"
        403 -> "WebDAV 拒绝本次操作（HTTP 403），请核对存档目录和访问权限。"
        404 -> "WebDAV 目录或所选版本不存在，请检查路径或刷新列表。"
        407 -> "WebDAV 所用代理要求身份验证，请检查网络线路。"
        409 -> "WebDAV 拒绝建立存档目录，请检查远端路径。"
        412 -> "云端已存在同名版本，服务器拒绝覆盖。"
        413 -> "服务器拒绝接收此大小的存档。"
        408, 504 -> "WebDAV 响应超时（HTTP $code）。"
        423 -> "云端目录已锁定（HTTP 423），请稍后再试。"
        429 -> "WebDAV 限制了请求频率（HTTP 429）。"
        503 -> "WebDAV 服务暂不可用（HTTP 503）。"
        507 -> "WebDAV 存档空间不足。"
        else -> "WebDAV 存档请求失败（HTTP $code）。"
    }, accessDenied = code == 401 || code == 403,
        retryWindow = GalRetryWindow.create(code, retryAfterMillis(response.headers["Retry-After"], serverDate = response.headers["Date"])))
}

private val galCloudListBody = object : OutgoingContent.ByteArrayContent() {
    private val request = """<D:propfind xmlns:D="DAV:"><D:prop><D:resourcetype/><D:getcontentlength/></D:prop></D:propfind>""".encodeToByteArray()
    override val contentType: ContentType = ContentType.parse("application/xml; charset=utf-8")
    override val contentLength: Long = request.size.toLong()
    override fun bytes(): ByteArray = request
}

private fun Element.davName() = tagName().substringAfter(':').lowercase()
private fun Element.davChild(name: String): Element? = children().firstOrNull { it.davName() == name }
private fun Element.davStatus(): Int? =
    davChild("status")?.text()?.trim()?.split(webDavStatusSeparator)?.getOrNull(1)?.toIntOrNull()

private fun readGalCloudListing(
    xml: String, pairing: String, localKey: (String) -> String, onDeniedChild: () -> Unit,
    inspect: (String, String, Long?) -> Unit,
): List<GalCloudSaveVersion> {
    if (xml.contains("<!DOCTYPE", ignoreCase = true) || xml.contains("<!ENTITY", ignoreCase = true)) {
        throw GalCloudRequestFailure("WebDAV 返回了无法读取的存档目录。")
    }
    val root = Ksoup.parse(xml, parser = Parser.xmlParser()).davChild("multistatus")
        ?: throw GalCloudRequestFailure("WebDAV 未返回存档目录列表。")
    var readable = false
    val versions = root.children().asSequence().filter { it.davName() == "response" }.mapNotNull { response ->
        // Only use a name from the selected collection. Never fetch the server's href verbatim.
        val href = response.davChild("href")?.text()?.trim()?.takeIf { it.length in 1..8192 } ?: return@mapNotNull null
        if ('?' in href || '#' in href) return@mapNotNull null
        // 207 is a response envelope. An access error nested in it must not look
        // like a successful empty listing or authorize another upload.
        val status = response.davStatus()
        val fields = response.children().filter { it.davName() == "propstat" }
        val properties = fields.filter { it.davStatus() == 200 }.mapNotNull { it.davChild("prop") }
        if (status == 401 || status == 403 || properties.isEmpty() && fields.any { it.davStatus() == 401 || it.davStatus() == 403 }) {
            if (href.trimEnd('/').substringAfterLast('/') == pairing || href == "." || href == "./" || href == "/")
                throw GalCloudRequestFailure("WebDAV 拒绝读取存档目录，请核对账号和访问权限。", accessDenied = true)
            onDeniedChild()
            return@mapNotNull null
        }
        if (status != null && status !in 200..299 || properties.isEmpty()) return@mapNotNull null
        readable = true
        val name = href.substringAfterLast('/')
        val match = galCloudVersionPattern.matchEntire(name) ?: return@mapNotNull null
        val parent = href.substringBeforeLast('/', "").substringAfterLast('/')
        if ('/' in href && parent != pairing) return@mapNotNull null
        if (properties.any { it.davChild("resourcetype")?.davChild("collection") != null }) {
            return@mapNotNull null
        }
        val size = properties.firstNotNullOfOrNull { it.davChild("getcontentlength")?.text()?.trim()?.toLongOrNull() }
        if (size != null && size !in 1..GAL_CLOUD_ARCHIVE_BYTES) return@mapNotNull null
        inspect(href, name, size)
        Triple(name, match.groupValues[1].toLong(), size)
    }.distinctBy { it.first }
        .sortedWith(compareByDescending<Triple<String, Long, Long?>> { it.second }.thenBy { it.first })
        .take(50).map { (name, time, bytes) -> GalCloudSaveVersion(name, time, bytes, localKey(name)) }.toList()
    if (!readable) throw GalCloudRequestFailure("WebDAV 未返回可核对的存档列表，请检查目录权限后刷新。")
    return versions
}

private suspend fun HttpResponse.copyGalCloudBody(output: OutputStream, maximum: Long): Long {
    val announced = headers["Content-Length"]?.toLongOrNull()
    if (announced != null && announced !in 0..maximum) throw GalCloudRequestFailure("云端内容超过同步上限。")
    val input = bodyAsChannel()
    val buffer = ByteArray(32 * 1024)
    var total = 0L
    while (!input.isClosedForRead) {
        currentCoroutineContext().ensureActive()
        val count = input.readAvailable(buffer, 0, buffer.size)
        if (count < 0) break
        total += count
        if (total > maximum) throw GalCloudRequestFailure("云端内容超过同步上限。")
        output.write(buffer, 0, count)
    }
    input.closedCause?.let { throw it }
    if (announced != null && announced != total) throw GalCloudRequestFailure("云端内容传输不完整，请重试。")
    return total
}

private class GalCloudArchiveBody(private val path: Path, override val contentLength: Long) : OutgoingContent.WriteChannelContent() {
    override val contentType: ContentType = ContentType.parse("application/zip")

    override suspend fun writeTo(channel: ByteWriteChannel) = withContext(Dispatchers.IO) {
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(32 * 1024)
            var total = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                check(total <= contentLength) { "本机存档 ZIP 在传输时发生变化。" }
                channel.writeFully(buffer, 0, count)
            }
            check(total == contentLength) { "本机存档 ZIP 在传输时发生变化。" }
        }
    }
}

private class BoundedGalCloudOutput(output: OutputStream) : FilterOutputStream(output) {
    private var size = 0L

    override fun write(value: Int) {
        checkSize(1)
        out.write(value)
    }

    override fun write(buffer: ByteArray, offset: Int, count: Int) {
        checkSize(count)
        out.write(buffer, offset, count)
    }

    private fun checkSize(count: Int) {
        size += count
        check(size <= GAL_CLOUD_ARCHIVE_BYTES) { "存档 ZIP 超过同步上限。" }
    }
}
