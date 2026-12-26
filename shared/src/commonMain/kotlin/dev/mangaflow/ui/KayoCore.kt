package dev.mangaflow.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class CoreTransfer(val pages: Int, val total: Int)
private data class TransferUpdate(val active: CoreTransfer?, val completed: Boolean, val failed: Boolean)

/** Observe one running task in this profile. A queued or paused chapter supplies no progress. */
@Composable
internal fun CoreActivity(store: DownloadStore, anime: AnimeController?, includes: Set<String>?, excludes: Set<String>) {
    var task by remember(store, includes, excludes) { mutableStateOf<CoreTransfer?>(null) }
    var result by remember(store, includes, excludes) { mutableStateOf<DownloadStatus?>(null) }
    LaunchedEffect(store, includes, excludes) {
        // Only report transitions from observed running tasks. Restored history,
        // profile changes, cancellations and disappearing items are not receipts.
        val watching = mutableMapOf<String, DownloadRunIdentity>()
        val next = mutableMapOf<String, DownloadRunIdentity>()
        var clear: Job? = null
        store.entries.map { queue ->
            var active: CoreTransfer? = null
            var completed = false
            var failed = false
            next.clear()
            for (entry in queue) {
                val source = entry.manga.sourceId
                if (source in excludes || includes != null && source !in includes) continue
                if (entry.status == DownloadStatus.RUNNING) {
                    next[entry.id] = watching[entry.id]?.takeIf { it.matches(entry) } ?: DownloadRunIdentity(entry)
                    if (active == null) active = CoreTransfer(entry.completedPages, entry.totalPages)
                } else if (watching[entry.id]?.matches(entry) == true) {
                    if (entry.status == DownloadStatus.FAILED) failed = true
                    if (entry.status == DownloadStatus.COMPLETED) completed = true
                }
            }
            if (next != watching) {
                watching.clear()
                watching.putAll(next)
            }
            TransferUpdate(active, completed, failed)
        }.distinctUntilChanged { previous, current ->
            !current.completed && !current.failed && previous == current
        }.flowOn(Dispatchers.Default).collect { (active, completed, failed) ->
            task = active
            if (failed || completed && active == null && result != DownloadStatus.FAILED) {
                clear?.cancel()
                result = if (failed) DownloadStatus.FAILED else DownloadStatus.COMPLETED
                clear = launch {
                    delay(if (failed) 3_200L else 1_450L)
                    result = null
                }
            } else if (active != null && result == DownloadStatus.COMPLETED) {
                clear?.cancel()
                result = null
            }
        }
    }
    val transfer = task
    val playing = anime?.mediaActive?.collectAsState()?.value == true
    val receipt = result
    if (transfer == null && !playing && receipt == null) return
    val colors = MaterialTheme.colorScheme
    val progress = transfer?.takeIf { it.total > 0 }?.let { (it.pages.toFloat() / it.total).coerceIn(0f, 1f) }
    val description = when {
        receipt == DownloadStatus.FAILED -> "下载失败，可在下载页重试"
        receipt == DownloadStatus.COMPLETED -> "下载完成"
        progress != null -> "下载中 ${(progress * 100).roundToInt()}%"
        transfer != null -> "下载中"
        else -> "正在播放"
    }
    // The parent owns expanded/collapsed state. Append the activity to its spoken label.
    Box(Modifier.size(36.dp).semantics { contentDescription = description }) {
        if (progress != null) Canvas(Modifier.fillMaxSize()) {
            val width = 2.dp.toPx()
            drawArc(colors.primary, -90f, progress * 360f, false,
                topLeft = Offset(width / 2f, width / 2f),
                size = Size(size.width - width, size.height - width),
                style = Stroke(width = width, cap = StrokeCap.Round))
        }
        if (receipt != null || progress == null) {
            val failed = receipt == DownloadStatus.FAILED
            val icon = when (receipt) {
                DownloadStatus.FAILED -> Icons.Outlined.PriorityHigh
                DownloadStatus.COMPLETED -> Icons.Outlined.Check
                else -> if (playing && transfer == null) Icons.Outlined.PlayArrow else Icons.Outlined.FileDownload
            }
            val motion = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
            val lift = remember(receipt) { Animatable(0f) }
            if (motion && receipt == DownloadStatus.COMPLETED) LaunchedEffect(lift) {
                lift.animateTo(1f, tween(360))
            }
            Icon(icon, null, Modifier.align(Alignment.BottomEnd).offset(x = 2.dp, y = 1.dp).size(14.dp).graphicsLayer {
                val t = lift.value
                if (motion && !failed) translationY = -3.dp.toPx() * 4f * t * (1f - t)
            }.background(if (failed) colors.error else colors.primary, CircleShape).padding(2.dp),
                tint = if (failed) colors.onError else colors.onPrimary)
        }
    }
}
