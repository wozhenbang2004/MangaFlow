package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalDownloadQueue(
    library: GalGameLibrary,
    onDismiss: () -> Unit,
    onViewWork: (GalOnlineGame) -> Unit,
    onPlay: (GalGame) -> Unit,
    onInstallApk: suspend (GalOnlineGame, String, GalDownloadedFile) -> Unit,
) {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    val downloads = library.downloads
    val states = downloads.states.entries.toList().asReversed()
    GalPanel("Galgame 下载", onDismiss) {
        if (states.isEmpty()) Text("暂无下载记录。")
        for ((id, state) in states.take(80)) key(id) {
            val file = state.file
            val owner = state.work
            val game = state.installedGameId?.let { wanted -> library.items.orEmpty().firstOrNull { it.id == wanted && !it.hidden } }
            val active = state.phase in setOf(GalDownloadPhase.WAITING, GalDownloadPhase.TRANSFERRING, GalDownloadPhase.PREPARING)
            val title = owner?.title ?: state.label ?: file?.fileName ?: "游戏文件"
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (owner != null && state.label != null && state.label != title) Text(state.label, style = MaterialTheme.typography.bodySmall)
            val phase = when (state.phase) {
                GalDownloadPhase.WAITING -> "排队中"
                GalDownloadPhase.TRANSFERRING -> "下载中"
                GalDownloadPhase.PREPARING -> "解压并入库中"
                GalDownloadPhase.READY -> if (game?.folderUri != null) "已入库" else "已下载"
                GalDownloadPhase.FAILED -> "下载失败"
            }
            val received = (state.received.takeIf { it > 0 }?.let { " · ${it / 1_048_576} MB" }).orEmpty()
            Text(phase + received, style = MaterialTheme.typography.bodySmall)
            if (active) {
                val total = state.total?.takeIf { it > 0 }
                if (total == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { (state.received.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth())
            }
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (active) MotionTextButton(onClick = { downloads.cancel(id) }) { Text("取消") }
                if (game != null && game.hasGalLaunchTarget() && galGameReadyToOpen(game)) {
                    MotionButton(onClick = { onPlay(game) }) { Text("开始游戏") }
                }
                if (owner != null) MotionTextButton(onClick = { onViewWork(owner) }) {
                    Text(if (state.phase == GalDownloadPhase.FAILED) "回版本页重试" else "查看作品版本")
                }
                if (file != null && !active) {
                    val apk = platformKind == PlatformKind.ANDROID && file.fileName.endsWith(".apk", ignoreCase = true)
                    MotionTextButton(onClick = {
                        scope.launch {
                            try {
                                if (!galDownloadedFileAvailable(context, file)) {
                                    downloads.forget(id)
                                    PlatformNotices.show("文件已移动或删除。")
                                    return@launch
                                }
                                if (apk && owner != null) onInstallApk(owner, id, file)
                                else if (!openGalDownloadedFile(context, file)) PlatformNotices.show("系统无法打开这个文件。")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                PlatformNotices.show(failure.message?.take(140) ?: "无法打开这个下载文件。")
                            }
                        }
                    }) { Text(if (apk) "安装 APK" else "打开下载位置") }
                }
            }
            HorizontalDivider()
        }
    }
}
