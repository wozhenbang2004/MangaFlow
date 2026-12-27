package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.mangaflow.data.SourceException
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.NetworkFailureKind
import dev.mangaflow.net.networkFailureKind
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

internal class NovelReadInterrupted : Exception("读取已中断。请检查当前来源后重试。")

internal fun Throwable?.novelRetryAt(): Long? = (this as? SourceException)?.retryAfterSeconds
    ?.takeIf { it > 0L }?.let { monotonicTimeMillis() + it.coerceAtMost(86_400L) * 1_000L }

internal fun Throwable.novelReadMessage(fallback: String): String {
    if (this !is SourceException) return novelMessage(fallback)
    return when (httpStatus) {
        401 -> "来源要求登录，请先在原站核对账号。"
        403 -> "来源拒绝了本次访问，请核对权限。"
        209, 210 -> "来源要求额外验证，请查看原站提示。"
        429 -> "来源限制了请求频率。"
        503 -> "来源暂时繁忙。"
        else -> if (retryAfterSeconds > 0L) "来源暂时无法响应。" else novelMessage(fallback)
    }
}

internal fun novelRetryTime(deadline: Long): String {
    val remaining = (deadline - monotonicTimeMillis()).coerceAtLeast(0L)
    return formatInstantMillis(wallTimeMillis() + remaining + 999L,
        if (remaining >= 3_600_000L) "MM-dd HH:mm:ss" else "HH:mm:ss")
}

/** Render a local wall time for people, but use only the monotonic deadline to enable
 * retry. No ticking timer, implicit refresh or replay when the window ends. */
@Composable
internal fun rememberNovelRetryTime(deadline: Long?): String? {
    if (deadline == null) return null
    var label by remember(deadline) {
        mutableStateOf(if (deadline <= monotonicTimeMillis()) null else novelRetryTime(deadline))
    }
    if (label != null) LaunchedEffect(deadline) {
        delay((deadline - monotonicTimeMillis()).coerceAtLeast(0L))
        label = null
    }
    return label
}

/** One wake-up per distinct deadline, independent of the number of rows in a batch. */
@Composable
internal fun rememberNovelRetryCutoff(batch: Any?, nextDeadline: (Long) -> Long?): Long {
    var cutoff by remember(batch) { mutableLongStateOf(monotonicTimeMillis()) }
    val next = remember(batch, cutoff) { nextDeadline(cutoff) }
    if (next != null) LaunchedEffect(batch, next) {
        delay((next - monotonicTimeMillis()).coerceAtLeast(0L))
        cutoff = maxOf(next, monotonicTimeMillis())
    }
    return cutoff
}

/** A transport can cancel just its own call. A dismissed page, in contrast,
 * must still cancel normally and never publish a failure to its successor. */
internal suspend fun <T> novelReadResult(task: suspend () -> T): Result<T> = try {
    novelResult(task)
} catch (_: CancellationException) {
    currentCoroutineContext().ensureActive()
    Result.failure(NovelReadInterrupted())
}

internal fun Throwable?.novelConnectionFailure(): Boolean {
    if (this == null || this is NovelAccessException || this is DownloadRouteException ||
        this is SourceException && (httpStatus != null || retryAfterSeconds > 0L)) return false
    return when (networkFailureKind(this)) {
        null, NetworkFailureKind.TLS -> false
        else -> true
    }
}

/** Only an initial body request can offer an explicitly armed reconnect.
 * Adjacent turns and directory reads have manual actions only. */
@Composable
internal fun NovelReadingRecovery(
    title: String, error: String, network: Boolean, actionLabel: String?, onRetry: () -> Unit,
    offlineCount: Int = 0, onOffline: (() -> Unit)? = null, onStay: (() -> Unit)? = null,
    request: Long? = null, onReconnect: ((Long) -> Unit)? = null,
    retryAt: Long? = null,
) {
    val colors = MaterialTheme.colorScheme
    val waiting = rememberNovelRetryTime(retryAt)
    Column(Modifier.widthIn(max = 390.dp).fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface, textAlign = TextAlign.Center)
        Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        RecoveryHint(active = network, request = request, onReconnect = onReconnect)
        if (actionLabel != null) MotionButton(onRetry, Modifier.fillMaxWidth().heightIn(min = 44.dp), enabled = waiting == null) {
            Text(if (waiting == null) actionLabel else "$waiting 后可重试", textAlign = TextAlign.Center)
        }
        if (onOffline != null && offlineCount > 0)
            MotionTextButton(onOffline, Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                Text("查看本版已下载的 $offlineCount 章", textAlign = TextAlign.Center)
            }
        if (onStay != null) MotionTextButton(onStay, Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
            Text("继续读本章")
        }
    }
}
