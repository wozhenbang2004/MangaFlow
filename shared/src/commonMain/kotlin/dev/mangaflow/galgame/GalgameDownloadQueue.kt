package dev.mangaflow.galgame

import dev.mangaflow.ui.MangaFormField
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.mangaflow.ui.ManagementResultFilter
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.saveable.rememberSaveable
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

private enum class GalQueueGroup(val label: String) {
    ALL("全部"), WORKING("进行中"), ATTENTION("需处理"), READY("已下载")
}

private val GalDownloadState.queueGroup: GalQueueGroup
    get() = when (phase) {
        GalDownloadPhase.READY -> if (message == null) GalQueueGroup.READY else GalQueueGroup.ATTENTION
        GalDownloadPhase.FAILED -> GalQueueGroup.ATTENTION
        else -> GalQueueGroup.WORKING
    }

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
    val libraryGames = library.items.orEmpty()
    val installed = remember(libraryGames) { libraryGames.filterNot(GalGame::hidden).associateBy(GalGame::id) }
    // Version details and the library editor can temporarily replace the queue.
    // Keep view state only. Archive passwords remain local to their mounted file.
    var selection by rememberSaveable { mutableStateOf(GalQueueGroup.ALL.name) }
    val group = GalQueueGroup.entries.firstOrNull { it.name == selection } ?: GalQueueGroup.ALL
    var query by rememberSaveable { mutableStateOf("") }
    var limit by rememberSaveable(group, query) { mutableStateOf(16) }
    val term = query.trim()
    val matched = if (term.isBlank()) states else states.filter { (_, state) ->
        state.label?.contains(term, true) == true || state.work?.title?.contains(term, true) == true ||
            state.file?.fileName?.contains(term, true) == true
    }
    val counts = matched.groupingBy { it.value.queueGroup }.eachCount()
    val filtered = if (group == GalQueueGroup.ALL) matched else matched.filter { it.value.queueGroup == group }
    GalPanel(device?.let { "${it.title} 游戏下载" } ?: "游戏下载", onDismiss, maximumWidth = 700.dp) {
        if (states.isEmpty()) {
            Text("暂无下载记录。")
            return@GalPanel
        }
        MangaFormField(query, { query = it.take(160) },
            label = { Text("查找作品或文件名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            GalQueueGroup.entries.forEach { option ->
                val count = if (option == GalQueueGroup.ALL) matched.size else counts[option] ?: 0
                ManagementResultFilter("${option.label} $count", group == option, true) { selection = option.name }
            }
        }
        if (filtered.isEmpty()) MotionTextButton(onClick = { selection = GalQueueGroup.ALL.name; query = "" }) {
            Text("没有匹配记录，查看全部下载")
        }
        for ((id, state) in filtered.take(limit)) key(id) {
            val file = state.file
            val owner = state.work
            val game = state.installedGameId?.let(installed::get)
            val playable = game != null && game.hasGalLaunchTarget() && galGameReadyToOpen(game)
            val prepare = file?.isArchive == true && game?.folderUri == null && state.phase == GalDownloadPhase.READY
            var enterPassword by remember(file?.location) { mutableStateOf(false) }
            var password by remember(file?.location) { mutableStateOf("") }
            val active = state.queueGroup == GalQueueGroup.WORKING
            val title = owner?.title ?: state.label ?: file?.fileName ?: "游戏文件"
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow,
                RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                if (owner != null && state.label != null && state.label != title) Text(state.label, style = MaterialTheme.typography.bodySmall)
                val phase = when (state.phase) {
                    GalDownloadPhase.WAITING -> "排队中"
                    GalDownloadPhase.TRANSFERRING -> "下载中"
                    GalDownloadPhase.PREPARING -> "解压并入库中"
                    GalDownloadPhase.READY -> when {
                        state.message != null -> "已下载 · 需处理"
                        game != null -> "已入库"
                        prepare -> "已下载 · 待解压"
                        else -> "已下载"
                    }
                    GalDownloadPhase.FAILED -> "下载失败"
                }
                val signal = if (state.queueGroup == GalQueueGroup.ATTENTION) ManagementSignal.ATTENTION else when (state.phase) {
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
            }
        }
        if (filtered.size > limit) MotionTextButton(onClick = { limit += 16 }, modifier = Modifier.fillMaxWidth()) {
            Text("继续显示 · 还有 ${filtered.size - limit} 条")
        }
    }
}

@Composable
internal fun GalArchiveLocationButton(enabled: Boolean, onSelect: (String) -> Unit) {
    if (currentGalDownloadPlatform != GalDownloadPlatform.WINDOWS) return
    val picker = rememberFolderPicker { uri -> uri?.let(onSelect) }
    MotionTextButton(onClick = { picker.launch(null) }, enabled = enabled) { Text("选位置并解压") }
}
