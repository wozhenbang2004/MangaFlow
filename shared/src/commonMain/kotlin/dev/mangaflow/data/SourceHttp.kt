package dev.mangaflow.data

import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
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
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.withPermit
import kotlin.math.ceil

internal data class SourceCooldown(val deadline: Long, val status: Int)

internal data class SourceResponse(val text: String, val retryAfterSeconds: Long, val statusCode: Int = 200)

/** Anonymous and owner clients have distinct transports, jobs and cooldown maps, without shared cookies. */
internal fun sourceClient(http1Only: Boolean = false): NetworkClient = NetworkClient(http1Only = http1Only)

internal class SourceHttp(
    client: NetworkClient? = null,
    private val pauses: ConcurrentMap<String, SourceCooldown> = sharedPauses,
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
        private val sharedPauses = ConcurrentMap<String, SourceCooldown>()
        private val ACCOUNT_ERROR_CODES = setOf(209, 210, 400, 401, 403, 422, 429)

        /** Keep API status and deadline in a single atomic entry, without paths or request credentials. */
        private fun record(
            map: ConcurrentMap<String, SourceCooldown>, url: HttpUrl, status: Int, seconds: Long,
        ): Long {
            val delay = seconds.takeIf { it > 0 } ?: when (status) {
                209, 429 -> 60L
                503 -> 30L
                else -> return 0L
            }
            val now = monotonicTimeMillis()
            val incoming = SourceCooldown(now + delay.coerceAtMost(86_400L) * 1000L, status)
            val effective = map.merge(url.origin(), incoming) { current, next ->
                if (current.deadline > next.deadline) current else next
            }
            return (effective.deadline - now + 999L) / 1000L
        }

        fun deferRequests(url: String, status: Int, seconds: Long) {
            val target = url.toHttpUrlOrNull() ?: return
            record(sharedPauses, target, status, seconds)
        }

        private fun HttpUrl.origin() = "$scheme://$host:$port"
    }

    fun rememberPause(url: HttpUrl, seconds: Long, status: Int = 429) = record(pauses, url, status, seconds)

    suspend fun request(request: Request, operation: String, publicUrl: String = "", readAccountErrors: Boolean = false,
        pinnedRoute: DownloadRouteSnapshot? = null, maximumBytes: Long = MAX_TEXT_BYTES,
        decodeText: ((ByteArray) -> String)? = null,
        onTransfer: ((NetworkTransferObservation) -> Unit)? = null,
    ): SourceResponse {
        val origin = request.url.origin()
        pauses[origin]?.let { pause ->
            val remaining = pause.deadline - monotonicTimeMillis()
            if (remaining > 0) {
                val seconds = (remaining + 999L) / 1000L
                val action = when (pause.status) {
                    403 -> "来源拒绝访问"
                    503 -> "来源暂时繁忙"
                    408, 500, 502, 504 -> "来源暂时不可用"
                    else -> "来源暂时限制请求"
                }
                throw SourceException("$operation $action（${pause.status}），${seconds} 秒后可重试。",
                    publicUrl, seconds, httpStatus = pause.status)
            }
            pauses.remove(origin, pause)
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
        val supplied = retryAfterMillis(response.header("Retry-After"), serverDate = response.header("Date"))
            ?.let { ceil(it / 1000.0).toLong() } ?: 0L
        val status = response.code
        val retry = when (status) {
            209, 210, 403, 408, 429, 500, 502, 503, 504 -> rememberPause(request.url, supplied, status)
            else -> supplied
        }
        val wait = if (retry > 0) " ${retry} 秒后可重试。" else ""
        val accountPayload = readAccountErrors && status in ACCOUNT_ERROR_CODES && response.bytes.isNotEmpty()
        if (!accountPayload) {
            val detail = when (status) {
                503 -> "来源暂时繁忙（503）。"
                209, 210, 429 -> "来源暂时限制请求（$status），请查看原站提示。"
                401 -> "来源需要登录（401），请检查账号状态。"
                403 -> "来源拒绝访问（403），请查看原站访问提示。"
                else -> if (!response.isSuccessful) "暂时不可用（HTTP $status）。" else null
            }
            if (detail != null) throw SourceException("$operation $detail$wait", publicUrl, retry, httpStatus = status)
        }
        if (response.bytes.isEmpty()) throw SourceException("$operation 返回了空响应。", publicUrl)
        return SourceResponse(decodeText?.invoke(response.bytes) ?: response.text(), retry, response.code)
    }
}
