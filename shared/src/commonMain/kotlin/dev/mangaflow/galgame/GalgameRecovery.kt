package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.data.SourceFailureKind
import dev.mangaflow.data.SourceStage
import dev.mangaflow.data.sourceFailureSummary
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.net.NetworkFailureKind
import dev.mangaflow.net.networkFailureKind
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.ui.motion.MotionBusyIndicator
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// Passive OS samples only. Unknown connectivity never proves a provider is unavailable.
internal fun galOffline(context: PlatformContext) =
    ExperiencePolicyStore.get(context).usage.value.resources.networkAvailable == false

@Composable
internal fun rememberGalOffline(context: PlatformContext): Boolean {
    val samples = remember(context) {
        ExperiencePolicyStore.get(context).usage.map { it.resources.networkAvailable == false }.distinctUntilChanged()
    }
    val offline by samples.collectAsStateWithLifecycle(initialValue = galOffline(context))
    return offline
}

@Composable
internal fun galInForeground(): Boolean {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return lifecycle.isAtLeast(Lifecycle.State.STARTED)
}

/** The detail pane can remain composed offscreen to preserve drafts and scroll.
 * Scope only passive reads and artwork to it. Transfers, saves and play sessions
 * have independent owners and must survive covering or collapsing the pane. */
internal val LocalGalDetailReads = compositionLocalOf { false }

internal fun Exception.galConnectionFailure(): Boolean {
    if (galAccessDenied() || galStatus() != null || galRetryWindow() != null) return false
    if (networkFailureKind(this) != null) return true
    return sourceFailureSummary(SourceStage.SEARCH, this).kind == SourceFailureKind.NETWORK
}

// Shared transport timeouts can also refer to image transfers. A game request must
// never promise a resumable byte range or expose the address from the cause.
internal fun Exception.galNetworkHint(): String? = when (val kind = networkFailureKind(this)) {
    NetworkFailureKind.REQUEST_TIMEOUT, NetworkFailureKind.TRANSFER_TIMEOUT -> "网络传输超时，请检查连接后重试。"
    null -> null
    else -> "${kind.message}。"
}

@Composable
internal fun GalLoadingLine(label: String) {
    Row(Modifier.padding(vertical = 10.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        MotionBusyIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
