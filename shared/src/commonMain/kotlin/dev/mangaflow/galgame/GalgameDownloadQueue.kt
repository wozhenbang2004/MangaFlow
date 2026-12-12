package dev.mangaflow.galgame

import dev.mangaflow.ui.MangaFormField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import dev.mangaflow.ui.ManagementSignal
import dev.mangaflow.ui.ManagementStatusMark
import dev.mangaflow.ui.ManagementProgressTrack
import dev.mangaflow.ui.mangaMetricValueStyle
import dev.mangaflow.ui.measuredTransferPercent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.rememberFolderPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalDownloadQueue(
    library: GalGameLibrary,
    onDismiss: () -> Unit,
    onViewWork: (GalOnlineGame) -> Unit,
    onPlay: (GalGame) -> Unit,
    onEdit: (GalGame) -> Unit,
    onPrepare: (GalOnlineGame?, String, String?, String?) -> Unit,
    onInstallApk: suspend (GalOnlineGame?, String, GalDownloadedFile) -> Unit,
) {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    val downloads = library.downloads
    val device = currentGalDownloadPlatform
    val states = downloads.gameStates().entries.toList().asReversed()
    GalPanel(device?.let { "${it.title} 游戏下载" } ?: "游戏下载", onDismiss) {
        if (states.isEmpty()) Text("暂无下载记录。")
        for ((id, state) in states.take(80)) key(id) {
            val file = state.file
            val owner = state.work
            val game = state.installedGameId?.let { wanted -> library.items.orEmpty().firstOrNull { it.id == wanted && !it.hidden } }
            val playable = game != null && game.hasGalLaunchTarget() && galGameReadyToOpen(game)
            val prepare = file?.isArchive == true && game?.folderUri == null && state.phase == GalDownloadPhase.READY
            var enterPassword by remember(file?.location) { mutableStateOf(false) }
            var password by remember(file?.location) { mutableStateOf("") }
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
            val signal = when (state.phase) {
                GalDownloadPhase.WAITING -> ManagementSignal.QUEUED
                GalDownloadPhase.TRANSFERRING, GalDownloadPhase.PREPARING -> ManagementSignal.WORKING
                GalDownloadPhase.READY -> ManagementSignal.COMPLETE
                GalDownloadPhase.FAILED -> ManagementSignal.ATTENTION
            }
            val total = state.total?.takeIf { it > 0 && state.phase == GalDownloadPhase.TRANSFERRING }
            val amount = when {
                total != null -> "${measuredTransferPercent(state.received, total)}%"
                state.received >= 1_048_576L -> "${state.received / 1_048_576} MiB"
                state.received >= 1024L -> "${state.received / 1024} KiB"
                state.received > 0 -> "${state.received} B"
                else -> null
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ManagementStatusMark(signal, Modifier.size(18.dp))
                Text(phase, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (amount != null) Text(amount, style = mangaMetricValueStyle())
            }
            if (total != null) ManagementProgressTrack(
                (state.received.toDouble() / total).toFloat().coerceIn(0f, 1f),
                phase, MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth().height(4.dp),
                interpolateSteps = false)
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (prepare && enterPassword) {
                MangaFormField(password, { password = it.take(200) }, label = { Text("解压密码") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (active) MotionTextButton(onClick = { downloads.cancel(id) }) { Text("取消") }
                if (game != null && playable) {
                    MotionButton(onClick = { onPlay(game) }) { Text(game.playLabel()) }
                } else if (device != null && game?.folderUri != null) {
                    MotionTextButton(onClick = { onEdit(game) }) { Text(if (device == GalDownloadPlatform.WINDOWS) "选择启动文件" else "选择运行方式") }
                }
                if (prepare) {
                    MotionButton(onClick = {
                        onPrepare(owner, id, password.takeIf(String::isNotEmpty), null)
                        password = ""
                        enterPassword = false
                    }, enabled = library.loaded && !library.unreadable) { Text("解压并入库") }
                    GalArchiveLocationButton(enabled = library.loaded && !library.unreadable) { destination ->
                        onPrepare(owner, id, password.takeIf(String::isNotEmpty), destination)
                        password = ""
                        enterPassword = false
                    }
                    if (!enterPassword) MotionTextButton(onClick = { enterPassword = true }) { Text("输入解压密码") }
                }
                if (owner != null) MotionTextButton(onClick = { onViewWork(owner) }) {
                    Text(if (state.phase == GalDownloadPhase.FAILED) "回版本页重试" else "查看作品版本")
                }
                if (file != null && !active && !playable && device != null && galBinaryPlatform(file.fileName) == device) {
                    val apk = device == GalDownloadPlatform.ANDROID
                    MotionButton(onClick = {
                        scope.launch {
                            try {
                                if (downloads.gameState(id)?.file != file) return@launch
                                if (!galDownloadedFileAvailable(context, file)) {
                                    downloads.forget(id)
                                    PlatformNotices.show("文件已移动或删除。")
                                    return@launch
                                }
                                if (apk) onInstallApk(owner, id, file)
                                else if (!openGalDownloadedFile(context, file)) PlatformNotices.show("系统无法启动这个安装包。")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                PlatformNotices.show(failure.message?.take(140) ?: "无法启动这个安装包。")
                            }
                        }
                    }, enabled = library.loaded && !library.unreadable) {
                        Text(if (apk) "安装 APK" else "运行 ${file.fileName.substringAfterLast('.').uppercase()}")
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
internal fun GalArchiveLocationButton(enabled: Boolean, onSelect: (String) -> Unit) {
    if (currentGalDownloadPlatform != GalDownloadPlatform.WINDOWS) return
    val picker = rememberFolderPicker { uri -> uri?.let(onSelect) }
    MotionTextButton(onClick = { picker.launch(null) }, enabled = enabled) { Text("选位置并解压") }
}
