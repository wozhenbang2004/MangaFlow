package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class NovelReadInterrupted : Exception("读取已中断。请检查当前来源后重试。")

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
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.widthIn(max = 390.dp).fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface, textAlign = TextAlign.Center)
        Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        RecoveryHint(active = network, request = request, onReconnect = onReconnect)
        if (actionLabel != null) MotionButton(onRetry, Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
            Text(actionLabel, textAlign = TextAlign.Center)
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
