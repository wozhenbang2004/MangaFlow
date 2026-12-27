package dev.mangaflow.data

import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.NetworkTransferObservation
import dev.mangaflow.net.Request
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.platform.ConcurrentMap
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.withPermit
import kotlin.math.ceil

internal data class SourceResponse(val text: String, val retryAfterSeconds: Long, val statusCode: Int = 200)

/** Anonymous and owner clients have distinct transports, jobs and cooldown maps, without shared cookies. */
internal fun sourceClient(http1Only: Boolean = false): NetworkClient = NetworkClient(http1Only = http1Only)

internal class SourceHttp(
    client: NetworkClient? = null,
    private val pauses: ConcurrentMap<String, Long> = sharedPauses,
    private val sourceId: String? = null,
    private val http1Only: Boolean = false,
) {
    private val ordinaryClient by lazy { client ?: sourceClient(http1Only) }
    private val transportLock = SynchronizedObject()
    private val routedClients = mutableSetOf<NetworkClient>()
    fun cancelAll() {
        ordinaryClient.cancelAll()
        synchronized(transportLock) { routedClients.toList() }.forEach { it.cancelAll() }
    }
    companion object {
        const val MAX_TEXT_BYTES = 8L * 1024 * 1024
        private val sharedPauses = ConcurrentMap<String, Long>()
        private val ACCOUNT_ERROR_CODES = setOf(209, 210, 400, 401, 403, 422, 429)
    }
    fun rememberPause(url: HttpUrl, seconds: Long) {
        if (seconds <= 0) return
        val until = wallTimeMillis() + seconds.coerceAtMost(86_400) * 1_000
        pauses.merge(url.origin(), until) { current, incoming -> maxOf(current, incoming) }
    }
    suspend fun request(request: Request, operation: String, publicUrl: String = "", readAccountErrors: Boolean = false,
        pinnedRoute: DownloadRouteSnapshot? = null, maximumBytes: Long = MAX_TEXT_BYTES,
        decodeText: ((ByteArray) -> String)? = null,
        onTransfer: ((NetworkTransferObservation) -> Unit)? = null,
    ): SourceResponse {
        val remaining = pauses[request.url.origin()]?.minus(wallTimeMillis()) ?: 0
        if (remaining > 0) {
            val seconds = ceil(remaining / 1000.0).toLong()
            throw SourceException("$operation 暂时受限，请在 ${seconds} 秒后重试。", publicUrl, seconds)
        }
        val frozen = if (pinnedRoute == null) currentCoroutineContext()[ChapterDownloadTransport] else null
        val route = pinnedRoute ?: if (frozen == null) {
            (sourceId ?: ReviewProviders.routingOwner(request.url.host))?.let { DownloadRoutingStore.activeSourceSnapshot(it) }
                ?: DownloadRoutingStore.activeDefaultSnapshot()
        } else null
        val owned = route?.takeIf { pinnedRoute != null || it.mode != DownloadRouteMode.SYSTEM }?.let {
            NetworkClient(http1Only = http1Only, route = it, onTransfer = onTransfer)
        }
        if (owned != null) synchronized(transportLock) { routedClients.add(owned) }
        val transport = frozen?.client ?: owned ?: ordinaryClient
        val response = try {
            if (frozen?.connectionCheck == true) ConnectionProbeBudget.requests.withPermit { transport.execute(request, maximumBytes) }
            else transport.execute(request, maximumBytes)
        }
        catch (cancel: CancellationException) { throw cancel }
        catch (failure: DownloadRouteException) { throw failure }
        catch (failure: Exception) { throw SourceException("$operation 连接或数据读取失败，请检查网络后重试。", publicUrl, cause = failure) }
        finally {
            if (owned != null) synchronized(transportLock) { routedClients.remove(owned) }
            owned?.close()
        }
        if (response.isSuccessful) frozen?.onProbeResponse?.invoke()
        val retry = retryAfterMillis(response.header("Retry-After"))?.let { ceil(it / 1000.0).toLong() }
            ?: when (response.code) { 429 -> 60L; 503 -> 30L; else -> 0L }
        when (response.code) {
            503 -> {
                rememberPause(request.url, retry)
                throw SourceException("$operation 来源暂时繁忙，请稍后重试。", publicUrl, retry, httpStatus = 503)
            }
            209, 210, 429 -> {
                rememberPause(request.url, retry)
                if (!readAccountErrors) {
                    val reason = runCatching {
                        val text = response.bytes.take(4096).toByteArray().decodeToString()
                        (JSONObject(text).opt("message") as? String)?.trim()?.take(240)
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                    throw SourceException("$operation 来源返回提示（${response.code}）" +
                        (reason?.let { "：$it" } ?: "，请稍后重试或查看原站提示。") +
                        (if (retry > 0) " ${retry} 秒后可重试。" else ""), publicUrl, retry, httpStatus = response.code)
                }
            }
            401, 403 -> if (!readAccountErrors) throw SourceException("$operation 被来源拒绝，请查看原站访问提示。", publicUrl, httpStatus = response.code)
        }
        if (!response.isSuccessful && !(readAccountErrors && response.code in ACCOUNT_ERROR_CODES)) {
            throw SourceException("$operation 暂时不可用（HTTP ${response.code}）。", publicUrl, httpStatus = response.code)
        }
        if (response.bytes.isEmpty()) throw SourceException("$operation 返回了空响应。", publicUrl,
            httpStatus = response.code.takeIf { readAccountErrors && it == 401 })
        return SourceResponse(decodeText?.invoke(response.bytes) ?: response.text(), retry, response.code)
    }
    private fun HttpUrl.origin() = "$scheme://$host:$port"
}
