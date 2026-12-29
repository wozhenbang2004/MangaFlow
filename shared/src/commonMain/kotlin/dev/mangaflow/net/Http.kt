package dev.mangaflow.net

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.content.OutgoingContent
import io.ktor.http.appendPathSegments
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodedPath
import io.ktor.http.takeFrom
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import dev.mangaflow.platform.monotonicTimeMillis
import okio.Buffer

/** Same source URL contract on every target, backed by Ktor's maintained URL parser. */
class HttpUrl internal constructor(internal val value: Url, private val hasFragment: Boolean = value.fragment.isNotEmpty()) {
    val scheme: String get() = value.protocol.name
    val host: String get() = value.host.lowercase()
    val port: Int get() = value.port
    val username: String get() = value.user.orEmpty()
    val password: String get() = value.password.orEmpty()
    val fragment: String? get() = value.fragment.takeIf { hasFragment }
    val encodedPath: String get() = value.encodedPath.ifEmpty { "/" }
    val pathSegments: List<String> get() = value.rawSegments.dropWhile { it.isEmpty() }
    val query: String? get() = value.encodedQuery.takeIf { it.isNotEmpty() || value.trailingQuery }
    val queryParameterNames: Set<String> get() = value.parameters.names()
    val querySize: Int get() = value.parameters.entries().sumOf { it.value.size }
    val isHttps: Boolean get() = scheme == "https"
    fun queryParameter(name: String): String? = value.parameters[name]
    fun newBuilder(): Builder = Builder(URLBuilder().takeFrom(value), hasFragment)
    fun resolve(link: String): HttpUrl? = runCatching {
        checkText(link)
        val next = URLBuilder().takeFrom(value).takeFrom(link).build()
        checked(next, '#' in link || (link.isEmpty() && hasFragment))
    }.getOrNull()
    override fun toString(): String = value.toString() + if (hasFragment && value.fragment.isEmpty() && !value.toString().contains('#')) "#" else ""
    override fun equals(other: Any?): Boolean = other is HttpUrl && toString() == other.toString()
    override fun hashCode(): Int = toString().hashCode()
    class Builder internal constructor(private val builder: URLBuilder, private var fragmentPresent: Boolean) {
        fun addPathSegment(segment: String) = apply { builder.appendPathSegments(segment, encodeSlash = true) }
        fun addPathSegments(segments: String) = apply { builder.appendPathSegments(segments, encodeSlash = false) }
        fun addQueryParameter(name: String, value: String?) = apply { builder.parameters.append(name, value.orEmpty()) }
        fun setQueryParameter(name: String, value: String?) = apply { builder.parameters.remove(name); addQueryParameter(name, value) }
        fun removeAllQueryParameters(name: String) = apply { builder.parameters.remove(name) }
        fun scheme(scheme: String) = apply { builder.protocol = URLProtocol.createOrDefault(scheme) }
        fun host(host: String) = apply { builder.host = host }
        fun port(port: Int) = apply { require(port in 1..65535); builder.port = port }
        fun fragment(fragment: String?) = apply { builder.fragment = fragment.orEmpty(); fragmentPresent = fragment != null }
        fun build(): HttpUrl = checked(builder.build(), fragmentPresent)
    }
    companion object {
        fun String.toHttpUrl(): HttpUrl {
            checkText(this)
            require(startsWith("https://", true) || startsWith("http://", true)) { "An absolute HTTP URL is required" }
            return checked(Url(this), '#' in this)
        }
        fun String.toHttpUrlOrNull(): HttpUrl? = runCatching { toHttpUrl() }.getOrNull()
        private fun checked(url: Url, hasFragment: Boolean): HttpUrl {
            require(url.protocol.name in setOf("https", "http") && url.host.isNotBlank() && url.port in 1..65535) { "Invalid HTTP URL" }
            return HttpUrl(url, hasFragment)
        }
        private fun checkText(value: String) { require(value.none { it.code < 0x20 || it.code == 0x7f || it == '\\' }) { "Unsafe URL text" } }
    }
}

class MediaType private constructor(val value: String) {
    companion object { fun String.toMediaType(): MediaType = MediaType(this) }
}
open class RequestBody(val bytes: ByteArray, val contentType: String?) {
    companion object { fun String.toRequestBody(type: MediaType? = null): RequestBody = RequestBody(encodeToByteArray(), type?.value) }
}
class FormBody private constructor(private val fields: List<Pair<String, String>>) : RequestBody(
    fields.joinToString("&") { (key, value) -> key.encodeURLParameter(spaceToPlus = true) + "=" + value.encodeURLParameter(spaceToPlus = true) }.encodeToByteArray(),
    "application/x-www-form-urlencoded",
) {
    val size: Int get() = fields.size
    fun name(index: Int): String = fields[index].first
    fun value(index: Int): String = fields[index].second
    class Builder {
        private val fields = mutableListOf<Pair<String, String>>()
        fun add(name: String, value: String) = apply { fields += name to value }
        fun build(): FormBody = FormBody(fields.toList())
    }
}
class Request private constructor(val url: HttpUrl, val method: String, val headers: Map<String, String>, val body: RequestBody?) {
    class Builder {
        private var url: HttpUrl? = null
        private var method = "GET"
        private var body: RequestBody? = null
        private val headers = linkedMapOf<String, String>()
        fun url(url: HttpUrl) = apply { this.url = url }
        fun url(url: String) = apply { this.url = with(HttpUrl) { url.toHttpUrl() } }
        fun header(name: String, value: String) = apply {
            require(name.isNotBlank() && name.none { it <= ' ' || it >= '\u007f' || it == ':' })
            require(value.none { it == '\r' || it == '\n' || it == '\u0000' })
            headers.keys.firstOrNull { it.equals(name, true) }?.let(headers::remove)
            headers[name] = value
        }
        fun get() = method("GET", null)
        fun post(body: RequestBody) = method("POST", body)
        fun method(name: String, body: RequestBody?) = apply { this.method = name; this.body = body }
        fun build(): Request = Request(requireNotNull(url), method, headers.toMap(), body)
    }
}

data class NetworkResponse(val code: Int, val headers: Map<String, String>, val bytes: ByteArray) {
    val isSuccessful: Boolean get() = code in 200..299
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
    fun text(): String = bytes.decodeToString()
}

data class NetworkTransferObservation(
    val code: Int?, val headers: Map<String, String>, val bytes: Long, val elapsedMillis: Long, val failed: Boolean,
)

/** Engines retain system TLS validation. Each client has isolated jobs and no cookie installation. */
internal expect fun platformHttpClient(http1Only: Boolean, route: DownloadRouteSnapshot?, observeRelayTraffic: Boolean,
    publicMediaOnly: Boolean = false, configure: HttpClientConfig<*>.() -> Unit): HttpClient

class NetworkClient(
    http1Only: Boolean = false,
    connectTimeoutMillis: Long = 15_000,
    readTimeoutMillis: Long = 30_000,
    callTimeoutMillis: Long = 45_000,
    acceptCompression: Boolean = true,
    route: DownloadRouteSnapshot? = null,
    observeRelayTraffic: Boolean = true,
    private val publicMediaOnly: Boolean = false,
    private val onTransfer: ((NetworkTransferObservation) -> Unit)? = null,
) {
    private val timeouts = Triple(connectTimeoutMillis, readTimeoutMillis, callTimeoutMillis)
    private val selectedRoute = route?.checkedActive()
    private val clientFactory: (Boolean) -> HttpClient = { publicMedia ->
        platformHttpClient(http1Only, selectedRoute, observeRelayTraffic, publicMedia) {
            expectSuccess = false
            followRedirects = false
            if (acceptCompression) install(ContentEncoding) { gzip(); deflate() }
            install(HttpTimeout) {
                this.connectTimeoutMillis = timeouts.first
                this.socketTimeoutMillis = timeouts.second
                this.requestTimeoutMillis = timeouts.third
            }
        }
    }
    private val client = clientFactory(false)
    private val mediaClientLock = SynchronizedObject()
    private var cleartextMediaClient: HttpClient? = null
    private var closed = false
    // HTTPS retains its existing selected proxy. Only newly supported HTTP media
    // needs a DNS-pinned transport; a manifest or subtitle selects it per request.
    private fun clientFor(url: HttpUrl): HttpClient = synchronized(mediaClientLock) {
        check(!closed) { "网络客户端已关闭" }
        if (publicMediaOnly && !url.isHttps) cleartextMediaClient ?: clientFactory(true).also { cleartextMediaClient = it }
        else client
    }
    private val activeLock = SynchronizedObject()
    private val active = mutableSetOf<Job>()
    fun cancelAll() { synchronized(activeLock) { active.toList() }.forEach { it.cancel() } }
    fun close() {
        val media = synchronized(mediaClientLock) { closed = true; cleartextMediaClient }
        cancelAll()
        client.close()
        media?.close()
    }
    suspend fun execute(request: Request, maximumBytes: Long = 8L * 1024 * 1024): NetworkResponse =
        executeWithCookies(request, maximumBytes, null)

    internal suspend fun executeWithCookies(request: Request, maximumBytes: Long,
        onSetCookies: ((List<String>) -> Unit)?,
    ): NetworkResponse = coroutineScope {
        val output = Buffer()
        val response = transfer(request, maximumBytes, { _, _ -> }, { buffer, count -> output.write(buffer, 0, count) },
            onSetCookies = onSetCookies)
        NetworkResponse(response.first, response.second, output.readByteArray())
    }
    /** A real bounded download path; chunks are delivered before the next read rather than buffered in memory. */
    suspend fun download(request: Request, maximumBytes: Long, onChunk: (ByteArray, Int) -> Unit, onProgress: (Long, Long) -> Unit = { _, _ -> }): NetworkResponse {
        val response = transfer(request, maximumBytes, onProgress, { bytes, count -> onChunk(bytes, count) })
        return NetworkResponse(response.first, response.second, ByteArray(0))
    }
    /** Validate response headers before opening an output or consuming its body. */
    internal suspend fun downloadWithHeaders(
        request: Request, maximumBytes: Long, onResponse: (NetworkResponse) -> Boolean,
        onChunk: suspend (ByteArray, Int) -> Unit,
    ): NetworkResponse {
        val response = transfer(request, maximumBytes, { _, _ -> }, onChunk, streaming = true) { code, headers ->
            onResponse(NetworkResponse(code, headers, ByteArray(0)))
        }
        return NetworkResponse(response.first, response.second, ByteArray(0))
    }

    /** One bounded HTTPS stream. The source never receives the PUT credentials or follows redirects. */
    internal suspend fun relayToPut(
        source: Request, target: Request, length: Long, prefixBytes: Int,
        verifyPrefix: (ByteArray) -> Unit, onWrite: (ByteArray, Int) -> Unit,
    ): NetworkResponse {
        require(source.method == "GET" && source.url.isHttps && source.body == null &&
            source.headers.keys.none { it.equals("Authorization", true) || it.equals("Cookie", true) })
        require(target.method == "PUT" && target.url.isHttps && target.body == null)
        require(prefixBytes in 1..262144 && length >= prefixBytes)
        val stream = object : OutgoingContent.WriteChannelContent() {
            override val contentLength = length
            override suspend fun writeTo(channel: ByteWriteChannel) {
                val prefix = ByteArray(prefixBytes)
                var filled = 0
                var sent = 0L
                suspend fun write(bytes: ByteArray, count: Int) {
                    channel.writeFully(bytes, 0, count)
                    sent += count
                    onWrite(bytes, count)
                }
                transfer(source, length, { _, _ -> }, { bytes, count ->
                    val take = minOf(count, prefix.size - filled)
                    if (take > 0) {
                        bytes.copyInto(prefix, filled, 0, take)
                        filled += take
                        if (filled == prefix.size) {
                            verifyPrefix(prefix)
                            write(prefix, filled)
                        }
                    }
                    if (count > take) {
                        if (take != 0) bytes.copyInto(bytes, 0, take, count)
                        write(bytes, count - take)
                    }
                }, streaming = true, timeoutMs = RELAY_TIMEOUT_MILLIS) { code, headers ->
                    val reply = NetworkResponse(code, headers, ByteArray(0))
                    check(code == 200 && reply.header("Content-Length")?.toLongOrNull() == length &&
                        reply.header("Content-Encoding")?.equals("identity", true) != false) {
                        "视频直链已改变或不允许读取完整原文件"
                    }
                    true
                }
                check(sent == length) { "视频传输中断，未收到完整原文件" }
            }
        }
        val result = transfer(target, 0L, { _, _ -> }, { _, _ -> },
            upload = stream, timeoutMs = RELAY_TIMEOUT_MILLIS) { _, _ -> false }
        return NetworkResponse(result.first, result.second, ByteArray(0))
    }
    /** Read at most the requested prefix and preserve bytes received before this read's deadline. */
    internal suspend fun readPrefix(request: Request, maximumBytes: Int, timeoutMs: Long,
        accept: (NetworkResponse) -> Boolean): NetworkResponse? {
        val body = Buffer()
        var accepted: Pair<Int, Map<String, String>>? = null
        val response = withTimeoutOrNull(timeoutMs) {
            transfer(request, maximumBytes.toLong(), { _, _ -> },
                { bytes, count -> body.write(bytes, 0, count) }, prefixOnly = true) { status, values ->
                accept(NetworkResponse(status, values, ByteArray(0))).also { read ->
                    if (read) accepted = status to values
                }
            }
        }
        val (code, headers) = response ?: accepted?.takeIf { body.size > 0L } ?: return null
        return NetworkResponse(code, headers, body.readByteArray())
    }
    private suspend fun transfer(
        request: Request, maximumBytes: Long, progress: (Long, Long) -> Unit,
        write: suspend (ByteArray, Int) -> Unit, streaming: Boolean = false,
        prefixOnly: Boolean = false,
        upload: OutgoingContent? = null, timeoutMs: Long = STREAM_TOTAL_TIMEOUT_MILLIS,
        onSetCookies: ((List<String>) -> Unit)? = null,
        acceptResponse: (Int, Map<String, String>) -> Boolean = { _, _ -> true },
    ): Pair<Int, Map<String, String>> = coroutineScope {
        selectedRoute?.checkedActive()
        require(maximumBytes >= 0)
        val job = currentCoroutineContext()[Job]!!
        synchronized(activeLock) { active.add(job) }
        val started = monotonicTimeMillis()
        var observedCode: Int? = null
        var observedHeaders: Map<String, String> = emptyMap()
        var received = 0L
        var failed = false
        var cancelled = false
        val responseTimedOut = CompletableDeferred<Unit>()
        // Darwin does not support Ktor's connect timeout. This deadline also bounds
        // DNS/TLS/response-header waiting on every engine, then retires on headers.
        val responseDeadline = if (streaming) launch {
            delay(STREAM_RESPONSE_TIMEOUT_MILLIS)
            responseTimedOut.complete(Unit)
            throw NetworkTransferException(NetworkFailureKind.RESPONSE_TIMEOUT,
                "等待来源响应超时，请稍后重试")
        } else null
        try {
            clientFor(request.url).prepareRequest {
                // A progressing large image may take longer than the ordinary API
                // call budget. Inactivity remains independently bounded below.
                if (streaming || upload != null) timeout {
                    requestTimeoutMillis = timeoutMs
                    socketTimeoutMillis = STREAM_IDLE_TIMEOUT_MILLIS
                }
                url.takeFrom(request.url.toString())
                method = HttpMethod.parse(request.method)
                request.headers.forEach { (name, value) -> headers.append(name, value) }
                if (upload != null) setBody(upload)
                request.body?.let { body ->
                    if (request.headers.keys.none { it.equals("Content-Type", true) }) body.contentType?.let { headers.append("Content-Type", it) }
                    setBody(body.bytes)
                }
            }.execute { response ->
                responseDeadline?.cancel()
                if (selectedRoute?.mode == DownloadRouteMode.PROXY && response.status.value == 407) {
                    throw DownloadRouteException("这个代理需要身份验证；当前仅支持无需账号密码的 HTTP / SOCKS 代理。")
                }
                val responseHeaders = response.headers.entries().associate { it.key to it.value.joinToString(", ") }
                onSetCookies?.invoke(response.headers.getAll("Set-Cookie").orEmpty())
                observedCode = response.status.value
                observedHeaders = responseHeaders
                if (!acceptResponse(response.status.value, responseHeaders)) return@execute response.status.value to responseHeaders
                val announced = response.headers["Content-Length"]?.toLongOrNull()
                require(prefixOnly || announced == null || announced <= maximumBytes) { "Response exceeds the size limit" }
                val input = response.bodyAsChannel()
                val buffer = ByteArray(16 * 1024)
                var lastByteAt = monotonicTimeMillis()
                progress(0, announced ?: -1)
                while (!input.isClosedForRead && (!prefixOnly || received < maximumBytes)) {
                    currentCoroutineContext().ensureActive()
                    val length = if (prefixOnly) minOf(buffer.size.toLong(), maximumBytes - received).toInt() else buffer.size
                    val count = if (streaming) {
                        val remaining = STREAM_IDLE_TIMEOUT_MILLIS - (monotonicTimeMillis() - lastByteAt)
                        if (remaining <= 0L) throw streamIdleTimeout(received)
                        withTimeoutOrNull(remaining) { input.readAvailable(buffer) }
                            ?: throw streamIdleTimeout(received)
                    } else input.readAvailable(buffer, 0, length)
                    if (count < 0) break
                    if (count == 0) continue
                    received += count
                    require(received <= maximumBytes) { "Response exceeds the size limit" }
                    write(buffer, count)
                    lastByteAt = monotonicTimeMillis()
                    progress(received, announced ?: -1)
                }
                if (!prefixOnly || received < maximumBytes) input.closedCause?.let { throw it }
                response.status.value to responseHeaders
            }
        } catch (cancel: CancellationException) {
            cancelled = !responseTimedOut.isCompleted
            failed = responseTimedOut.isCompleted
            throw cancel
        } catch (failure: Exception) {
            failed = true
            // A truncated read is a transport failure here. Keep EOF from parsers and
            // local files outside this classification, and leave writes to their owner.
            if (request.method == "GET" && !streaming && failure is okio.EOFException) {
                val kind = NetworkFailureKind.CONNECTION
                throw NetworkTransferException(kind, kind.message, failure)
            }
            if (streaming && failure !is NetworkTransferException) {
                networkFailureKind(failure)?.let { identified ->
                    val kind = if (identified == NetworkFailureKind.TRANSFER_TIMEOUT && received == 0L)
                        NetworkFailureKind.RESPONSE_TIMEOUT else identified
                    throw NetworkTransferException(kind, kind.message, failure)
                }
            }
            throw failure
        } finally {
            responseDeadline?.cancel()
            synchronized(activeLock) { active.remove(job) }
            if (!cancelled) runCatching {
                onTransfer?.invoke(NetworkTransferObservation(observedCode, observedHeaders, received,
                    monotonicTimeMillis() - started, failed))
            }
        }
    }
}

private const val STREAM_RESPONSE_TIMEOUT_MILLIS = 45_000L
private const val STREAM_IDLE_TIMEOUT_MILLIS = 45_000L
private const val STREAM_TOTAL_TIMEOUT_MILLIS = 30L * 60L * 1000L
private const val RELAY_TIMEOUT_MILLIS = 12L * 60L * 60L * 1000L

private fun streamIdleTimeout(received: Long) = NetworkTransferException(
    if (received == 0L) NetworkFailureKind.RESPONSE_TIMEOUT else NetworkFailureKind.TRANSFER_TIMEOUT,
    if (received == 0L) "来源尚未返回图片数据，请稍后重试" else "图片传输已停止响应，稍后从有效断点继续",
)
