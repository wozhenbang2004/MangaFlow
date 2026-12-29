@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package dev.mangaflow.storage

import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.NetworkResponse
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.storage.*
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.io.encoding.Base64

data class WebDavBackupConfig(
    val endpoint: String = "", val username: String = "", val remotePath: String = DEFAULT_REMOTE_PATH,
    val hasPassword: Boolean = false, val lastUploadAt: Long = 0L, val lastDownloadAt: Long = 0L,
) {
    val configured: Boolean get() = endpoint.isNotBlank() && remotePath.isNotBlank()
    companion object { const val DEFAULT_REMOTE_PATH = "MangaFlow/reading-backup.json" }
}

/** In-memory credentials for one accepted transfer; never serialized or included in diagnostics. */
internal class WebDavTransferSnapshot internal constructor(
    val config: WebDavBackupConfig, internal val password: String, val route: DownloadRouteSnapshot,
    internal val revision: Long,
)

/** Short-lived confirmation only. Never keep a password, print payloads or persist the server validator. */
internal class WebDavOverwriteReview(
    val existing: LibraryBackupInfo, val incoming: LibraryBackupInfo, val selected: Set<ReadingBackupPart>,
    internal val payload: String, internal val etag: String, internal val revision: Long,
    internal val route: DownloadRouteSnapshot,
)

internal data class WebDavCompanionDocument(val payload: String?, val etag: String?) {
    val version = WebDavCompanionVersion(payload != null, etag)
}

internal class WebDavCompanionVersion(val exists: Boolean, val etag: String?) {
    val writable: Boolean get() = !exists || etag != null
}

internal class WebDavCompanionConflict : IllegalStateException("另一设备已更新远端记录，请重新比较。")

/** The same bounded HTTPS WebDAV protocol on every platform, with an OS-protected secret. */
class WebDavBackupStore(private val context: PlatformContext) {
    private val disk = preferences(context, "mangaflow_webdav_backup")
    private val _config = MutableStateFlow(readConfig())
    val config: StateFlow<WebDavBackupConfig> = _config.asStateFlow()

    // Shared by all wrappers for these preferences. Timestamps are not configuration changes.
    internal val connectionRevision: StateFlow<Long> = revisions.asStateFlow()

    private fun requireRevision(expected: Long) {
        if (expected != revisions.value) throw ReadingBackupFailure("WebDAV 连接已更改，请重新读取。")
    }

    suspend fun saveConfiguration(endpoint: String, username: String, remotePath: String, password: String?): WebDavBackupConfig =
        saveAtRevision(endpoint, username, remotePath, password, connectionRevision.value).first

    internal suspend fun saveAtRevision(endpoint: String, username: String, remotePath: String, password: String?,
        expected: Long): Pair<WebDavBackupConfig, Long> = withContext(Dispatchers.IO) {
        require(username.length <= 512) { "WebDAV 用户名过长。" }
        require(password == null || password.length <= 4096) { "WebDAV 密码过长。" }
        val nextUrl = normalizeEndpoint(endpoint)
        val nextUsername = username.trim()
        val nextPath = normalizeRemotePath(remotePath).joinToString("/")
        synchronized(lock) {
            requireRevision(expected)
            val previous = readConfig()
            val oldUrl = previous.endpoint.toHttpUrlOrNull()
            if (previous.hasPassword && password == null &&
                (oldUrl?.host != nextUrl.host || oldUrl?.port != nextUrl.port || previous.username != nextUsername))
                throw ReadingBackupFailure("更换服务器或用户名后，请重新输入 WebDAV 密码。")
            val editor = disk.edit().putString("endpoint", nextUrl.toString()).putString("username", nextUsername).putString("remote_path", nextPath)
            if (previous.endpoint != nextUrl.toString() || previous.username != nextUsername || previous.remotePath != nextPath) {
                editor.remove("last_upload").remove("last_download")
            }
            // Write a replacement to the inactive OS-protected slot. The server and the
            // slot pointer then change in one commit, even if the process dies between writes.
            val oldKey = secretKey()
            val nextKey = if (previous.hasPassword && oldKey == SECRET) ALTERNATE_SECRET else SECRET
            if (password != null) {
                if (password.isNotEmpty()) writeSecret(context, nextKey, password)
                editor.putBoolean("secret_ref", password.isNotEmpty())
                    .putBoolean("alternate_secret", password.isNotEmpty() && nextKey == ALTERNATE_SECRET)
                    .remove("secret_iv").remove("secret_value")
            }
            try {
                commitConfiguration(editor)
            } catch (failure: ReadingBackupFailure) {
                if (!password.isNullOrEmpty()) runCatching { deleteSecret(context, nextKey) }
                throw failure
            }
            if (password != null && previous.hasPassword) runCatching { deleteSecret(context, oldKey) }
            revisions.value += 1L
            readConfig().also { _config.value = it } to revisions.value
        }
    }

    private fun secretKey() = if (disk.getBoolean("alternate_secret", false)) ALTERNATE_SECRET else SECRET

    private fun commitConfiguration(editor: PreferencesEditor) {
        val previous = disk.all
        if (runCatching { editor.commit() }.getOrDefault(false)) return
        // Both preference implementations update memory before persistence. Restore that
        // view too, otherwise a later probe or flush could use the failed configuration.
        val rollback = disk.edit().clear()
        previous.forEach { (key, value) ->
            when (value) {
                is String -> rollback.putString(key, value)
                is Boolean -> rollback.putBoolean(key, value)
                is Long -> rollback.putLong(key, value)
                is Int -> rollback.putInt(key, value)
                is Float -> rollback.putFloat(key, value)
                is Set<*> -> rollback.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        runCatching { rollback.commit() }
        throw ReadingBackupFailure("无法写入 WebDAV 配置，请检查本机可用空间后重试。")
    }

    suspend fun clearConfiguration() = clearAtRevision(connectionRevision.value)

    internal suspend fun clearAtRevision(expected: Long) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            requireRevision(expected)
            commitConfiguration(disk.edit().clear())
            revisions.value += 1L
            _config.value = readConfig()
            val primary = runCatching { deleteSecret(context, SECRET) }
            val alternate = runCatching { deleteSecret(context, ALTERNATE_SECRET) }
            if (primary.isFailure || alternate.isFailure)
                throw ReadingBackupFailure("已清除连接，部分凭据未删除，请检查系统凭据存储。")
        }
    }

    internal suspend fun captureTransfer(route: DownloadRouteSnapshot,
        expected: Long = connectionRevision.value): WebDavTransferSnapshot = withContext(Dispatchers.IO) {
        synchronized(lock) {
            requireRevision(expected)
            val credentials = credentialsLocked()
            WebDavTransferSnapshot(credentials.first, credentials.second, route, expected)
        }
    }

    /** A read-only collection request; does not create directories, transfer a backup or update timestamps. */
    internal fun connectionProbeConfigured(): Boolean = synchronized(lock) { readConfig().configured }

    internal suspend fun connectionProbeRequest(): Request = withContext(Dispatchers.IO) {
        val credentials = readCredentials()
        val base = normalizeEndpoint(credentials.first.endpoint)
        requestBuilder(base, credentials).header("Depth", "0").header("Accept", "application/xml, text/xml")
            .method("PROPFIND", RequestBody("<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/></d:prop></d:propfind>".encodeToByteArray(), "application/xml"))
            .build()
    }

    /** Opaque equality guard only; neither the hash nor its input enters diagnostic output. */
    internal suspend fun connectionProbeIdentity(): String = withContext(Dispatchers.IO) {
        if (!connectionProbeConfigured()) return@withContext "unconfigured"
        val credentials = readCredentials()
        dev.mangaflow.platform.sha256((credentials.first.endpoint + "\u0000" + credentials.first.username +
            "\u0000" + credentials.first.remotePath + "\u0000" + credentials.second).encodeToByteArray())
            .joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
    }

    /** Read the exact remote file version and freeze the chosen local snapshot before showing Replace.
     * A GET here cannot create directories or mark a backup downloaded. */
    internal suspend fun reviewOverwrite(
        library: LibraryStore, selected: Set<ReadingBackupPart>, snapshot: WebDavTransferSnapshot,
    ): WebDavOverwriteReview = withContext(Dispatchers.IO) {
        val parts = selected.toSet()
        require(parts.isNotEmpty())
        checkCompanionConnection(snapshot)
        val client = transferClient(snapshot.route)
        try {
            val url = buildUrl(normalizeEndpoint(snapshot.config.endpoint), normalizeRemotePath(snapshot.config.remotePath))
            val response = execute(client, requestBuilder(url, snapshot.config to snapshot.password)
                .get().header("Cache-Control", "no-cache").build(), "读取待替换的备份")
            if (response.code == 404) throw ReadingBackupFailure("没有同名备份，请关闭覆盖并选择新建上传。")
            ensureSuccessful(response, "读取待替换的备份")
            if (response.code != 200 || response.header("Content-Range") != null)
                throw ReadingBackupFailure("没有取得完整的远端备份，请更改文件名后另存。")
            val etag = strongETag(response)
                ?: throw ReadingBackupFailure("服务器未提供可靠的文件版本，请更改文件名后另存。")
            checkCompanionConnection(snapshot)
            val existing = library.inspectBackup(response.text())
            val payload = library.exportBackup(parts)
            val incoming = library.inspectBackup(payload)
            if (!incoming.available.containsAll(parts)) throw ReadingBackupFailure("所选项目未能完整导出，请重新检查。")
            checkCompanionConnection(snapshot)
            WebDavOverwriteReview(existing, incoming, parts, payload, etag, snapshot.revision, snapshot.route)
        } finally { client.close() }
    }

    suspend fun upload(payload: String) = upload(payload,
        captureTransfer(DownloadRoutingStore.get(context).snapshot(DownloadCategory.WEBDAV)))

    internal suspend fun upload(payload: String, snapshot: WebDavTransferSnapshot,
        review: WebDavOverwriteReview? = null): Unit = withContext(Dispatchers.IO) {
        if (review != null && (snapshot.revision != review.revision || snapshot.route != review.route ||
                payload != review.payload)) throw ReadingBackupFailure("上传内容、连接或线路已变化，请重新对照。")
        val bytes = payload.encodeToByteArray()
        require(bytes.isNotEmpty() && bytes.size <= MAX_BACKUP_BYTES) { "阅读备份为空或超过 8 MiB，已停止上传。" }
        val credentials = snapshot.config to snapshot.password
        var transfer: NetworkClient? = null
        try {
            val client = transferClient(snapshot.route)
            transfer = client
            val base = normalizeEndpoint(credentials.first.endpoint)
            val segments = normalizeRemotePath(credentials.first.remotePath)
            checkCompanionConnection(snapshot)
            if (review == null) segments.dropLast(1).indices.forEach { index ->
                requireRevision(snapshot.revision)
                val url = buildUrl(base, segments.take(index + 1), collection = true)
                val response = execute(client, requestBuilder(url, credentials).method("MKCOL", RequestBody(ByteArray(0), null)).build(), "准备 WebDAV 目录")
                if (response.code != 405) ensureSuccessful(response, "准备 WebDAV 目录")
            }
            val url = buildUrl(base, segments)
            // An explicit read catches existing files even on servers that ignore conditional PUT.
            requireRevision(snapshot.revision)
            val head = execute(client, requestBuilder(url, credentials).header("Cache-Control", "no-cache")
                .method("HEAD", null).build(), "核对远端备份")
            val remote = if (head.code == 404 || head.code == 405 || head.code == 501 ||
                (review != null && head.isSuccessful && strongETag(head) == null)) {
                requireRevision(snapshot.revision)
                execute(client, requestBuilder(url, credentials).get().header("Cache-Control", "no-cache").build(), "核对远端备份")
            } else head
            val request = requestBuilder(url, credentials)
                .method("PUT", RequestBody(bytes, "application/json; charset=utf-8"))
            if (remote.code == 404) {
                if (review != null) throw ReadingBackupFailure("已对照的远端备份被移除。请重新核对或选择新建。")
                request.header("If-None-Match", "*")
            } else {
                ensureSuccessful(remote, "核对远端备份")
                if (review == null) throw ReadingBackupFailure("远端已有备份。请更改文件名，或先对照再覆盖。")
                val etag = strongETag(remote)
                    ?: throw ReadingBackupFailure("服务器未提供可靠的文件版本。请更改远端文件名后另存。")
                if (etag != review.etag) throw ReadingBackupFailure("另一设备已更改远端备份，请重新对照。")
                request.header("If-Match", review.etag)
            }
            checkCompanionConnection(snapshot)
            val response = try {
                execute(client, request.build(), "上传阅读备份")
            } catch (failure: ReadingBackupFailure) {
                // A connection loss after PUT is ambiguous. Never resend the write.
                null
            }
            if (response != null) {
                if (response.code == 412) throw ReadingBackupFailure("另一设备已更改远端备份，请重新对照。")
                ensureSuccessful(response, "上传阅读备份")
            }
            // A server can acknowledge a write before the file is readable. Report success only
            // if a fresh GET from the same saved connection returns the entire local snapshot.
            val confirmed = try {
                checkCompanionConnection(snapshot)
                val stored = execute(client, requestBuilder(url, credentials).get()
                    .header("Cache-Control", "no-cache").build(), "确认已上传的备份")
                stored.code == 200 && stored.header("Content-Range") == null && stored.bytes.contentEquals(bytes)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { false }
            if (!confirmed) throw ReadingBackupFailure("上传结果未核实，请预览远端备份后再操作。未重复上传。")
            rememberTransfer(upload = true, snapshot = snapshot)
        } finally { transfer?.close() }
    }

    suspend fun download(): String = download(
        captureTransfer(DownloadRoutingStore.get(context).snapshot(DownloadCategory.WEBDAV)))

    internal suspend fun download(snapshot: WebDavTransferSnapshot): String = withContext(Dispatchers.IO) {
        checkCompanionConnection(snapshot)
        val credentials = snapshot.config to snapshot.password
        var transfer: NetworkClient? = null
        try {
            val client = transferClient(snapshot.route)
            transfer = client
            val base = normalizeEndpoint(credentials.first.endpoint)
            val response = execute(client, requestBuilder(buildUrl(base, normalizeRemotePath(credentials.first.remotePath)), credentials)
                .get().header("Cache-Control", "no-cache").header("Accept", "application/json, text/plain;q=0.8")
                .build(), "下载阅读备份")
            ensureSuccessful(response, "下载阅读备份")
            if (response.code != 200 || response.header("Content-Range") != null || response.bytes.isEmpty())
                throw ReadingBackupFailure("远端备份为空或响应不完整，请重新读取。")
            checkCompanionConnection(snapshot)
            val payload = response.text()
            rememberTransfer(upload = false, snapshot = snapshot)
            payload
        } finally { transfer?.close() }
    }

    internal fun checkCompanionConnection(snapshot: WebDavTransferSnapshot) = synchronized(lock) {
        requireRevision(snapshot.revision)
        val (current, secret) = credentialsLocked()
        if (current.endpoint != snapshot.config.endpoint || current.username != snapshot.config.username ||
            current.remotePath != snapshot.config.remotePath || secret != snapshot.password)
            throw ReadingBackupFailure("WebDAV 连接已更改，请重新读取。")
    }

    private fun strongETag(response: NetworkResponse): String? = response.header("ETag")?.trim()?.takeIf { value ->
        value.length in 2..512 && value.first() == '"' && value.last() == '"' &&
            value.drop(1).dropLast(1).all { it.code >= 33 && it.code != 127 && it != '"' }
    }

    internal suspend fun readCompanion(name: String, snapshot: WebDavTransferSnapshot,
        sharedDirectory: Boolean = false): WebDavCompanionDocument =
        withCompanionSession(name, snapshot, sharedDirectory) { read() }

    internal suspend fun writeCompanion(name: String, payload: String, expected: WebDavCompanionDocument,
        snapshot: WebDavTransferSnapshot, sharedDirectory: Boolean = false) =
        withCompanionSession(name, snapshot, sharedDirectory) { write(payload, expected.version) }

    /** Keep one route, document and connection pool for a conditional write and its receipt. */
    internal suspend fun <T> withCompanionSession(name: String, snapshot: WebDavTransferSnapshot,
        sharedDirectory: Boolean, action: suspend CompanionSession.() -> T): T = withContext(Dispatchers.IO) {
        val client = transferClient(snapshot.route)
        try {
            CompanionSession(name, snapshot, sharedDirectory, client).action()
        } finally { client.close() }
    }

    internal inner class CompanionSession(
        name: String,
        private val snapshot: WebDavTransferSnapshot,
        private val sharedDirectory: Boolean,
        private val client: NetworkClient,
    ) {
        private val credentials = snapshot.config to snapshot.password
        private val base = normalizeEndpoint(snapshot.config.endpoint)
        private val path = companionPath(snapshot, name, sharedDirectory)

        suspend fun read(): WebDavCompanionDocument {
            checkCompanionConnection(snapshot)
            val response = execute(client, requestBuilder(buildUrl(base, path), credentials).get()
                .header("Accept", "application/json").build(), "读取 WebDAV 记录")
            checkCompanionConnection(snapshot)
            if (response.code == 404) return WebDavCompanionDocument(null, null)
            ensureSuccessful(response, "读取 WebDAV 记录")
            check(response.code == 200 && response.header("Content-Range") == null && response.bytes.isNotEmpty()) {
                "远端记录为空或响应不完整，请重新读取。"
            }
            return WebDavCompanionDocument(response.text(), strongETag(response))
        }

        /** Require the exact reviewed strong ETag, or reserve a previously missing filename. */
        suspend fun write(payload: String, expected: WebDavCompanionVersion) {
            check(expected.writable) { "WebDAV 服务器未提供可安全核对的记录版本，请检查服务器设置。" }
            val bytes = payload.encodeToByteArray()
            require(bytes.isNotEmpty() && bytes.size <= MAX_BACKUP_BYTES) { "记录为空或超过 8 MiB，已停止上传。" }
            if (!expected.exists && !sharedDirectory) path.dropLast(1).indices.forEach { index ->
                checkCompanionConnection(snapshot)
                val url = buildUrl(base, path.take(index + 1), collection = true)
                val response = execute(client, requestBuilder(url, credentials)
                    .method("MKCOL", RequestBody(ByteArray(0), null)).build(), "准备 WebDAV 目录")
                if (response.code != 405) ensureSuccessful(response, "准备 WebDAV 目录")
            }
            checkCompanionConnection(snapshot)
            val request = requestBuilder(buildUrl(base, path), credentials)
                .method("PUT", RequestBody(bytes, "application/json; charset=utf-8"))
            if (!expected.exists) request.header("If-None-Match", "*")
            else request.header("If-Match", requireNotNull(expected.etag))
            val response = execute(client, request.build(), "写入 WebDAV 记录")
            if (response.code == 412) throw WebDavCompanionConflict()
            ensureSuccessful(response, "写入 WebDAV 记录")
        }
    }

    private fun companionPath(snapshot: WebDavTransferSnapshot, name: String, sharedDirectory: Boolean): List<String> {
        require(name.matches(Regex("[a-z0-9.-]{1,120}")) && name !in setOf(".", "..")) { "WebDAV 记录名称无效。" }
        val backing = normalizeRemotePath(snapshot.config.remotePath)
        val filename = if (sharedDirectory) name else backing.last() + "." + name
        require(filename != backing.last()) { "WebDAV 记录与备份重名。" }
        return backing.dropLast(1) + filename
    }

    private fun transferClient(route: DownloadRouteSnapshot) = NetworkClient(
        connectTimeoutMillis = 20_000, readTimeoutMillis = 40_000, callTimeoutMillis = 60_000,
        route = route,
    )

    private suspend fun execute(client: NetworkClient, request: Request, operation: String): NetworkResponse = try {
        client.execute(request, MAX_BACKUP_BYTES.toLong())
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (failure: DownloadRouteException) { throw failure }
    catch (failure: Exception) { throw ReadingBackupFailure("$operation 连接或读取失败，请检查网络、HTTPS 证书和地址。", failure) }

    private fun requestBuilder(url: HttpUrl, credentials: Pair<WebDavBackupConfig, String>): Request.Builder {
        val builder = Request.Builder().url(url).header("User-Agent", "MangaFlow-WebDAV").header("Cache-Control", "no-store")
        if (credentials.first.username.isNotEmpty() || credentials.second.isNotEmpty()) {
            builder.header("Authorization", "Basic " + Base64.Default.encode("${credentials.first.username}:${credentials.second}".encodeToByteArray()))
        }
        return builder
    }
    private fun readCredentials(): Pair<WebDavBackupConfig, String> = synchronized(lock) { credentialsLocked() }
    private fun credentialsLocked(): Pair<WebDavBackupConfig, String> {
        val current = readConfig()
        check(current.configured) { "请先填写 WebDAV HTTPS 地址和远端文件。" }
        val password = if (current.hasPassword) readSecret(context, secretKey()) ?: error("已保存的 WebDAV 密码无法读取，请重新输入。") else ""
        return current to password
    }
    private fun rememberTransfer(upload: Boolean, snapshot: WebDavTransferSnapshot) = synchronized(lock) {
        if (snapshot.revision != revisions.value) {
            if (upload) throw ReadingBackupFailure("已上传到原连接。WebDAV 配置已变化，请核对远端文件。")
            throw ReadingBackupFailure("WebDAV 连接已更改，请重新读取。")
        }
        val expected = snapshot.config
        val current = readConfig()
        if (current.endpoint == expected.endpoint && current.username == expected.username &&
            current.remotePath == expected.remotePath) {
            disk.edit().putLong(if (upload) "last_upload" else "last_download", wallTimeMillis()).apply()
            _config.value = readConfig()
        }
    }
    private fun readConfig() = WebDavBackupConfig(
        endpoint = disk.getString("endpoint", "").orEmpty().trim(), username = disk.getString("username", "").orEmpty().trim(),
        remotePath = disk.getString("remote_path", WebDavBackupConfig.DEFAULT_REMOTE_PATH).orEmpty().trim().ifBlank { WebDavBackupConfig.DEFAULT_REMOTE_PATH },
        hasPassword = disk.getBoolean("secret_ref", false) || (!disk.getString("secret_iv", null).isNullOrBlank() && !disk.getString("secret_value", null).isNullOrBlank()),
        lastUploadAt = disk.getLong("last_upload", 0), lastDownloadAt = disk.getLong("last_download", 0),
    )
    private fun normalizeEndpoint(raw: String): HttpUrl {
        require(raw.length <= 4096) { "WebDAV 地址过长。" }
        val url = raw.trim().toHttpUrlOrNull() ?: error("请输入完整的 WebDAV HTTPS 地址。")
        require(url.scheme == "https") { "WebDAV 只允许使用 HTTPS 地址。" }
        require(url.username.isEmpty() && url.password.isEmpty()) { "请不要把账号密码写进 URL。" }
        require(url.query == null && url.fragment == null) { "WebDAV 地址不能包含查询参数或片段。" }
        return url.newBuilder().apply { if (!url.encodedPath.endsWith('/')) addPathSegment("") }.build()
    }
    private fun normalizeRemotePath(raw: String): List<String> {
        val value = raw.trim().replace('\\', '/')
        require(value.length <= 1024) { "远端文件路径过长。" }
        val segments = value.split('/').filter { it.isNotBlank() }
        require(segments.isNotEmpty() && segments.size <= 32) { "请填写层级不超过 32 的远端备份文件路径。" }
        require(segments.none { it in setOf(".", "..") || it.any { character -> character.code < 32 || character == '\u007f' } }) { "远端文件路径包含无效字符。" }
        return segments
    }
    private fun buildUrl(base: HttpUrl, segments: List<String>, collection: Boolean = false): HttpUrl = base.newBuilder().apply {
        segments.forEach { addPathSegment(it) }
        if (collection) addPathSegment("")
    }.build()
    private fun ensureSuccessful(response: NetworkResponse, operation: String) {
        if (response.isSuccessful) return
        val wait = retryAfterMillis(response.header("Retry-After"), serverDate = response.header("Date"))
            ?.takeIf { it > 0L }?.let { "建议等 ${(it + 999L) / 1000L} 秒后再试。" } ?: "请稍后重试。"
        throw ReadingBackupFailure(when (response.code) {
            301, 302, 303, 307, 308 -> "WebDAV 地址发生重定向，请填写跳转后的最终 HTTPS 地址。"
            401 -> "WebDAV 需要身份验证，请检查账号和密码。"
            403 -> "WebDAV 拒绝访问（403），请核对这个目录的权限。"
            404 -> "远端还没有阅读备份，或 WebDAV 路径不存在。"
            405 -> "服务器不允许执行 $operation，请检查 WebDAV 目录权限。"
            409 -> "远端目录不存在，且服务器拒绝自动创建。"
            413 -> "服务器拒绝了过大的阅读备份。"
            423 -> "远端备份正被锁定，请稍后重试。"
            429 -> "WebDAV 请求过于频繁。$wait"
            503 -> "WebDAV 服务繁忙。$wait"
            507 -> "WebDAV 存储空间不足。"
            else -> "$operation 暂时不可用（HTTP ${response.code}）。"
        })
    }
    companion object {
        private const val SECRET = "webdav.password"
        private const val ALTERNATE_SECRET = "webdav.password.alternate"
        // The background network checker can create a separate store for the same preferences.
        private val lock = StorageLock()
        private val revisions = MutableStateFlow(0L)
        private const val MAX_BACKUP_BYTES = 8 * 1024 * 1024
        private val instanceLock = StorageLock()
        private var instance: WebDavBackupStore? = null
        fun get(context: PlatformContext): WebDavBackupStore = synchronized(instanceLock) {
            instance ?: WebDavBackupStore(applicationContext(context)).also { instance = it }
        }
    }
}
