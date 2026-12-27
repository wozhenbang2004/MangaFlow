package dev.mangaflow.storage

import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.NetworkResponse
import dev.mangaflow.net.Request
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.sha256File
import dev.mangaflow.platform.storage.StorageAtomicFile
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.StorageOutput
import dev.mangaflow.platform.storage.syncStorageFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okio.IOException
import okio.FileSystem
import okio.HashingSink
import okio.SYSTEM
import okio.buffer

/** Exact request identity survives pause/retry generations; generation still guards publication. */
internal fun downloadPagePartial(destination: StorageFile, url: String, headers: Map<String, String>): StorageFile {
    val identity = buildString {
        append(url.length).append(':').append(url)
        pageHeaders(headers).entries.sortedBy { it.key.lowercase() }.forEach { (name, value) ->
            append(name.length).append(':').append(name.lowercase())
            append(value.length).append(':').append(value)
        }
    }
    val digest = sha256(identity.encodeToByteArray()).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
    return StorageFile(destination.parentFile, destination.name + ".resume-" + digest + ".part")
}

internal fun discardDownloadPartial(partial: StorageFile) {
    val metadata = resumeFile(partial)
    for (file in listOf(partial, metadata, StorageFile(metadata.path + ".new"), StorageFile(metadata.path + ".bak"))) {
        if (file.exists() && !file.delete()) throw DownloadStorageException("无法清理未完成的图片，请检查存储空间")
    }
}

/** Stream exact unencoded bytes; append only after a matching strong validator and range. */
internal suspend fun downloadPageFile(
    url: String, headers: Map<String, String>, partial: StorageFile, client: NetworkClient? = null,
    onDigest: (String) -> Unit,
    onProgress: (DownloadPageProgress) -> Unit = {},
): Pair<Int, Int> {
    var target = url.toHttpUrlOrNull()?.takeIf { it.isHttps }
        ?: throw PermanentDownloadException("图片地址不是 HTTPS，已停止下载")
    var resume = readResume(partial, url)
    val prior = resume?.checkpoint
    if (prior != null && (partial.length() != prior.bytes || pageContentDigest(partial) != prior.digest)) resume = null
    if (resume == null) discardDownloadPartial(partial)
    var redirects = 0
    var restarted = false
    var requestHeaders = pageHeaders(headers)
    while (true) {
        currentCoroutineContext().ensureActive()
        val targetKey = resumeAddress(target.toString())
        val saved = resume?.takeIf { it.targetKey == targetKey }
        val offset = if (saved != null) partial.length() else 0L
        var writeOffset = offset
        var received = 0L
        var expectedBytes: Long? = null
        var expectedTotal: Long? = null
        var output: StorageOutput? = null
        var hashing: HashingSink? = null
        var returned = false
        onProgress(DownloadPageProgress(DownloadPhase.CONNECTING,
            retainedBytes = offset, expectedBytes = saved?.total))
        val request = Request.Builder().url(target).apply {
            requestHeaders.forEach { (name, value) -> header(name, value) }
            header("Accept-Encoding", "identity")
            if (saved != null && offset > 0L) {
                header("Range", "bytes=" + offset + "-")
                header("If-Range", saved.etag)
            }
        }.build()
        val response = try {
            try {
                (client ?: pageClient).downloadWithHeaders(request, MAX_PAGE_BYTES, onResponse = { response ->
                    if (response.code != 200 && response.code != 206) false
                    else {
                        val encoding = response.header("Content-Encoding")?.trim()
                        if (!encoding.isNullOrEmpty() && !encoding.equals("identity", true)) {
                            throw DownloadValidationException("来源未提供可安全保存的原图编码")
                        }
                        val lengthHeader = response.header("Content-Length")
                        val length = lengthHeader?.toLongOrNull()
                        if (lengthHeader != null && (length == null || length < 0L)) {
                            throw InvalidRangeResponse("图片长度响应无效")
                        }
                        if (response.code == 206) {
                            val previous = saved ?: throw InvalidRangeResponse("来源返回了无对应断点的图片")
                            val range = parseRange(response.header("Content-Range"))
                                ?: throw InvalidRangeResponse("图片续传范围无效")
                            if (offset <= 0L || range.first != offset ||
                                previous.total != null && previous.total != range.total ||
                                length != null && length != range.last - range.first + 1L ||
                                response.header("ETag")?.trim()?.let { it != previous.etag } == true) {
                                throw InvalidRangeResponse("图片版本或续传范围已改变")
                            }
                            expectedBytes = range.last - range.first + 1L
                            expectedTotal = range.total
                            if (partial.length() != offset) throw InvalidRangeResponse("本地断点已变化")
                            resume = previous.copy(total = range.total, checkpoint = null)
                            saveResume(partial, url, requireNotNull(resume))
                            output = writeToDisk { partial.outputStream(append = true) }
                        } else {
                            if (length != null && length > MAX_PAGE_BYTES) {
                                throw PermanentDownloadException("图片超过本地保存大小上限")
                            }
                            if (response.header("Content-Range") != null) {
                                throw InvalidRangeResponse("图片完整响应包含异常范围")
                            }
                            discardDownloadPartial(partial)
                            writeOffset = 0L
                            expectedBytes = length
                            expectedTotal = length
                            output = writeToDisk {
                                val sink = HashingSink.sha256(FileSystem.SYSTEM.sink(partial.nativePath))
                                hashing = sink
                                StorageOutput(sink.buffer())
                            }
                            resume = response.header("ETag")?.trim()?.takeIf(::strongEtag)?.let {
                                ResumeState(targetKey, it, length)
                            }
                            resume?.let { saveResume(partial, url, it) }
                        }
                        onProgress(DownloadPageProgress(DownloadPhase.FIRST_BYTE_WAIT,
                            retainedBytes = writeOffset, expectedBytes = expectedTotal))
                        true
                    }
                }, onChunk = { bytes, count ->
                    if (writeOffset + received + count > MAX_PAGE_BYTES ||
                        expectedBytes?.let { received + count > it } == true) {
                        throw InvalidRangeResponse("图片实际长度超出响应范围")
                    }
                    writeToDisk { requireNotNull(output).write(bytes, 0, count) }
                    received += count
                    onProgress(DownloadPageProgress(DownloadPhase.TRANSFERRING,
                        receivedBytes = received, retainedBytes = writeOffset, expectedBytes = expectedTotal))
                }).also { returned = true }
            } finally {
                output?.let { stream ->
                    writeToDisk { stream.close(); syncStorageFile(partial) }
                    val state = resume
                    val retained = partial.length()
                    // On a controlled interruption keep the exact retained bytes. A process
                    // death before this point still requires the strong HTTP validator.
                    if (state != null && retained in 1L..MAX_PAGE_BYTES &&
                        (!returned || expectedTotal?.let { it != retained } == true ||
                            expectedBytes?.let { it != received } == true)) {
                        if (retained != writeOffset + received) discardDownloadPartial(partial)
                        else {
                            val digest = hashing?.hash?.hex() ?: writeToDisk { sha256File(partial.path) }
                            saveResume(partial, url, state.copy(checkpoint = PartialCheckpoint(retained, digest)))
                        }
                    }
                }
            }
        } catch (invalid: InvalidRangeResponse) {
            discardDownloadPartial(partial)
            resume = null
            if (restarted) throw DownloadValidationException(invalid.message ?: "图片续传失败，请重试", invalid)
            restarted = true
            continue
        }
        currentCoroutineContext().ensureActive()
        if (response.code in REDIRECT_CODES) {
            val next = response.header("Location")?.let(target::resolve)?.takeIf { it.isHttps }
            if (next == null || ++redirects > 4) {
                throw PermanentDownloadException("图片地址跳转无效，请刷新并重试", true)
            }
            if (target.scheme != next.scheme || target.host != next.host || target.port != next.port) {
                requestHeaders = requestHeaders.filterKeys { it.lowercase() !in setOf(
                    "authorization", "cookie", "x-api-key", "x-access-token") }
            }
            target = next
            continue
        }
        if (response.code == 416 && saved != null && !restarted) {
            discardDownloadPartial(partial)
            resume = null
            restarted = true
            continue
        }
        if (response.code != 200 && response.code != 206) throw responseFailure(response)
        if (expectedBytes?.let { received != it } == true ||
            expectedTotal?.let { partial.length() != it } == true) {
            throw DownloadValidationException("图片尚未传输完整，稍后继续下载")
        }
        onProgress(DownloadPageProgress(DownloadPhase.VERIFYING,
            receivedBytes = received, retainedBytes = writeOffset, expectedBytes = expectedTotal))
        val bounds = storageImageBounds(partial)
        if (bounds == null) {
            discardDownloadPartial(partial)
            throw DownloadValidationException("来源返回的内容不是可读取的图片")
        }
        // No bytes from a previous range request may be omitted from the digest.
        onDigest(hashing?.hash?.hex() ?: pageContentDigest(partial))
        return bounds
    }
}

private data class PartialCheckpoint(val bytes: Long, val digest: String)
private data class ResumeState(
    val targetKey: String, val etag: String, val total: Long?, val checkpoint: PartialCheckpoint? = null,
)
private fun resumeAddress(url: String): String =
    sha256(url.encodeToByteArray()).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
private fun String.isResumeDigest(): Boolean = length == 64 && all { it in '0'..'9' || it in 'a'..'f' }
private data class ByteRange(val first: Long, val last: Long, val total: Long)
private class InvalidRangeResponse(message: String) : IOException(message)

private fun parseRange(value: String?): ByteRange? {
    val match = value?.trim()?.let { RANGE.matchEntire(it) } ?: return null
    val first = match.groupValues[1].toLongOrNull() ?: return null
    val last = match.groupValues[2].toLongOrNull() ?: return null
    val total = match.groupValues[3].toLongOrNull() ?: return null
    return ByteRange(first, last, total).takeIf { first >= 0L && last >= first && last < total && total <= MAX_PAGE_BYTES }
}

private fun strongEtag(value: String): Boolean = value.length in 2..4096 &&
    value.first() == '"' && value.last() == '"' &&
    value.substring(1, value.lastIndex).all { it.code in 0x21..0x7e && it != '"' }

private fun readResume(partial: StorageFile, url: String): ResumeState? = runCatching {
    val metadata = resumeFile(partial)
    val info = FileSystem.SYSTEM.metadataOrNull(partial.nativePath) ?: return@runCatching null
    val meta = FileSystem.SYSTEM.metadataOrNull(metadata.nativePath) ?: return@runCatching null
    if (!info.isRegularFile || info.symlinkTarget != null || (info.size ?: 0L) !in 1L..MAX_PAGE_BYTES ||
        !meta.isRegularFile || meta.symlinkTarget != null || (meta.size ?: 0L) !in 1L..65536L) return@runCatching null
    val json = JSONObject(StorageAtomicFile(metadata).openRead().bufferedReader().use { it.readText() })
    if (json.optString("partial") != partial.name) return@runCatching null
    val targetKey = when (json.optInt("schema")) {
        1 -> {
            if (json.optString("url") != url) return@runCatching null
            val original = json.optString("target").toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return@runCatching null
            resumeAddress(original.toString())
        }
        2 -> {
            if (json.optString("originKey") != resumeAddress(url)) return@runCatching null
            json.optString("targetKey").takeIf { it.isResumeDigest() } ?: return@runCatching null
        }
        else -> return@runCatching null
    }
    val etag = json.optString("etag").takeIf(::strongEtag) ?: return@runCatching null
    val total = json.optLong("total", -1L).takeIf { it >= 0L }
    if (total != null && (total > MAX_PAGE_BYTES || partial.length() > total)) return@runCatching null
    val checkpoint = if (!json.has("retained") && !json.has("digest")) null else {
        val length = json.optLong("retained")
        val digest = json.optString("digest")
        if (length !in 1L..MAX_PAGE_BYTES || !digest.isResumeDigest()) return@runCatching null
        PartialCheckpoint(length, digest)
    }
    ResumeState(targetKey, etag, total, checkpoint)
}.getOrNull()

private fun saveResume(partial: StorageFile, url: String, state: ResumeState) = writeToDisk {
    val atomic = StorageAtomicFile(resumeFile(partial))
    val stream = atomic.startWrite()
    try {
        stream.write(JSONObject().apply {
            put("schema", 2)
            put("originKey", resumeAddress(url))
            put("partial", partial.name)
            put("targetKey", state.targetKey)
            put("etag", state.etag)
            put("total", state.total ?: -1L)
            state.checkpoint?.let {
                put("retained", it.bytes)
                put("digest", it.digest)
            }
        }.toString().encodeToByteArray())
        atomic.finishWrite(stream)
    } catch (failure: Throwable) {
        atomic.failWrite(stream)
        throw failure
    }
}

private fun resumeFile(partial: StorageFile) = StorageFile(partial.path + ".json")
private fun pageHeaders(headers: Map<String, String>): Map<String, String> {
    val managed = setOf("host", "connection", "content-length", "transfer-encoding", "proxy-authorization",
        "proxy-connection", "accept-encoding", "range", "if-range")
    require(headers.size <= 64 && headers.entries.sumOf { it.key.length + it.value.length } <= 32_768) { "图片请求头超过限制。" }
    val normalized = linkedMapOf<String, String>()
    headers.forEach { (name, value) ->
        require(name.isNotBlank() && name.length <= 128 && name.all { it.code in 33..126 && it != ':' } &&
            value.length <= 8192 && value.none { it == '\r' || it == '\n' || it == '\u0000' }) { "图片请求头无效。" }
        if (name.lowercase() !in managed) normalized[name.lowercase()] = value
    }
    return normalized
}
private fun responseFailure(response: NetworkResponse): IOException = DownloadHttpException(
    response.code, retryAfterMillis(response.header("Retry-After"), serverDate = response.header("Date")),
)

internal class DownloadHttpException(
    val code: Int, val retryAfterMillis: Long? = null,
) : IOException(when (code) {
    401 -> "来源登录已失效（401），请检查登录状态"
    403 -> "来源拒绝访问（403），请检查来源授权或访问提示"
    404, 410 -> "图片地址已失效（$code），请刷新并重试"
    429 -> "来源暂时限流，请稍后重试"
    503 -> "来源暂时不可用，请在冷却后重试"
    else -> "图片下载失败（$code）"
}) {
    val retryable: Boolean get() = code == 408 || code == 429 || code in 500..599
    val needsSourceRefresh: Boolean get() = code == 404 || code == 410
}

internal class DownloadValidationException(message: String, cause: Throwable? = null) : IOException(message, cause)

internal class PermanentDownloadException(message: String, val needsSourceRefresh: Boolean = false) : IOException(message)
internal class DownloadStorageException(message: String, cause: Throwable? = null) : IOException(message, cause)
private inline fun <T> writeToDisk(action: () -> T): T = try { action() }
catch (failure: IOException) { throw DownloadStorageException("无法保存本地图片，请检查可用空间", failure) }
private const val MAX_PAGE_BYTES = 96L * 1024L * 1024L
private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
private val RANGE = Regex("^bytes ([0-9]+)-([0-9]+)/([0-9]+)$", RegexOption.IGNORE_CASE)
private val pageClient = NetworkClient(connectTimeoutMillis = 20_000, readTimeoutMillis = 45_000,
    callTimeoutMillis = 30L * 60L * 1000L, acceptCompression = false)
