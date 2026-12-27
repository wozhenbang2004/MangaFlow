package dev.mangaflow.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.delay

/** Only this text needs minute/second ticks. Never restart a button transition,
 * announce a live region or send a request from the countdown. */
@Composable
internal fun RetryWaitLabel(until: Long, action: String, modifier: Modifier = Modifier) {
    var remaining by remember(until) { mutableStateOf(until - monotonicTimeMillis()) }
    LaunchedEffect(until) {
        while (true) {
            remaining = until - monotonicTimeMillis()
            if (remaining <= 0L) break
            val step = if (remaining > 60_000L) 60_000L else 1_000L
            delay((remaining - 1L) % step + 1L)
        }
    }
    if (remaining <= 0L) return
    val duration = when {
        remaining > 3_600_000L -> {
            val minutes = (remaining + 59_999L) / 60_000L
            "约 ${minutes / 60} 小时" + if (minutes % 60 == 0L) "" else " ${minutes % 60} 分"
        }
        remaining > 60_000L -> "约 ${(remaining + 59_999L) / 60_000L} 分钟"
        else -> "${(remaining + 999L) / 1_000L} 秒"
    }
    Text("$duration 后可$action", modifier, style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}
