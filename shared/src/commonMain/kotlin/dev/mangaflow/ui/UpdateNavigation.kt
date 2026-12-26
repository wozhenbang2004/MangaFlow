package dev.mangaflow.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.update.UpdateInterruption
import dev.mangaflow.update.UpdatePhase
import dev.mangaflow.update.UpdateState

/** All shortcuts navigate to the same review surface. Installation stays an explicit action there. */
internal data class UpdateShortcut(val version: String, val phase: UpdatePhase, val status: String, val icon: ImageVector) {
    val description get() = "软件更新，$status，$version"
}

internal fun UpdateState.navigationShortcut(): UpdateShortcut? {
    val name = release?.versionName ?: return null
    fun link(label: String, icon: ImageVector = Icons.Outlined.FileDownload) =
        UpdateShortcut(name, phase, label, icon)
    return when (phase) {
        UpdatePhase.READY -> link("可安装", Icons.Outlined.SystemUpdate)
        UpdatePhase.DOWNLOADING -> link("正在下载")
        UpdatePhase.VERIFYING -> link("正在核对")
        UpdatePhase.CHECKING -> link("检查版本", Icons.Outlined.Refresh)
        UpdatePhase.ERROR -> link("更新异常", Icons.Outlined.Refresh)
        UpdatePhase.AVAILABLE -> when (interruption) {
            UpdateInterruption.PAUSED -> link("下载已暂停", Icons.Outlined.Pause)
            UpdateInterruption.FAILED -> link("下载未完成", Icons.Outlined.Refresh)
            null -> link(if (downloaded > 0L) "可继续下载" else "发现新版本")
        }
        UpdatePhase.CURRENT, UpdatePhase.IDLE -> null
    }
}

@Composable
internal fun DesktopUpdateButton(
    update: UpdateShortcut, enabled: Boolean, modifier: Modifier, onOpen: () -> Unit,
) {
    MotionIconButton(onClick = onOpen, modifier = modifier, enabled = enabled, tooltip = update.description) {
        Icon(update.icon, update.description, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.primary)
    }
}
