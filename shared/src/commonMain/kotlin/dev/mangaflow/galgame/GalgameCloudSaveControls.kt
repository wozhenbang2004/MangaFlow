package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.storage.WebDavBackupStore
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalCloudSaveControls(game: GalGame, library: GalGameLibrary, enabled: Boolean, refreshLocal: suspend () -> Unit) {
    var open by remember(game.id) { mutableStateOf(false) }
    MotionTextButton(onClick = { open = !open }) { Text(if (open) "收起云存档" else "WebDAV 云存档") }
    if (!open) return

    val context = LocalMangaContext.current
    val webdav = remember(context) { WebDavBackupStore.get(context) }
    val config by webdav.config.collectAsState()
    if (!config.configured) {
        Text("在设置的 WebDAV 备份中配置服务器后，即可在安卓和 Windows 间传输存档。",
            style = MaterialTheme.typography.bodySmall)
        return
    }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val prefs = remember(context) { preferences(context, "galgame_cloud_saves_v1") }
    val key = remember(game.id) { sha256(game.id.encodeToByteArray()).galCloudHex() }
    val defaultCode = remember(game.id, game.vndbId, game.bangumiId) { defaultGalCloudPairing(game) }
    var loaded by remember(key) { mutableStateOf(false) }
    var storedCode by remember(key) { mutableStateOf<String?>(null) }
    val pairing = storedCode ?: defaultCode
    var showPairing by remember(key) { mutableStateOf(false) }
    var input by remember(key) { mutableStateOf("") }
    var busy by remember(key) { mutableStateOf<String?>(null) }
    var job by remember(key) { mutableStateOf<Job?>(null) }
    var status by remember(key) { mutableStateOf("") }
    var failed by remember(key) { mutableStateOf(false) }
    var listing by remember(key, pairing, config.endpoint, config.remotePath, config.username) {
        mutableStateOf<GalCloudSaveListing?>(null)
    }
    var showAll by remember(listing) { mutableStateOf(false) }

    LaunchedEffect(prefs, key) {
        try {
            storedCode = withContext(Dispatchers.IO) { normalizedGalCloudPairing(prefs.getString(key)) }
            loaded = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
            status = "无法读取本机配对码。"
        }
    }

    val canAct = loaded && enabled && busy == null
    suspend fun savePairing(value: String?) {
        withContext(Dispatchers.IO) {
            val editor = prefs.edit()
            if (value == null) editor.remove(key) else editor.putString(key, value)
            check(editor.commit()) { "无法保存配对码，请检查本机存储空间。" }
        }
        storedCode = value
    }

    fun runCloud(label: String, operation: suspend () -> String) {
        if (!loaded || !enabled || busy != null) return
        busy = label
        status = ""
        failed = false
        job = scope.launch {
            try {
                status = operation()
            } catch (cancelled: CancellationException) {
                status = "已取消当前操作。"
                throw cancelled
            } catch (error: Exception) {
                failed = true
                status = error.message?.take(160) ?: "处理云存档失败。"
            } finally {
                busy = null
                job = null
            }
        }
    }

    Text("在两台设备使用相同的 WebDAV 目录。恢复前请确认游戏版本和存档格式一致。",
        style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionButton(onClick = {
            runCloud("正在打包并上传当前存档…") {
                // Keep the first used namespace addressable after metadata changes.
                if (storedCode == null) savePairing(pairing)
                try {
                    library.withSaveOperation(game.id) { current ->
                        val backup = createGalSaveBackup(context, current)
                        uploadGalCloudSave(context, current, backup.id, pairing)
                    }
                    listing = null
                    "已上传新的云端版本。"
                } finally {
                    refreshLocal()
                }
            }
        }, enabled = canAct && game.saveFolderUri != null) { Text("上传当前存档") }
        MotionTextButton(onClick = {
            runCloud("正在读取云端版本…") {
                val result = listGalCloudSaves(context, pairing)
                if (storedCode == null && result.versions.isNotEmpty()) savePairing(pairing)
                listing = result
                if (result.versions.isEmpty()) "这个配对暂无云端版本。" else ""
            }
        }, enabled = canAct) { Text("读取云端版本") }
        MotionTextButton(onClick = { showPairing = !showPairing }, enabled = canAct) {
            Text(if (showPairing) "收起配对" else "跨设备配对")
        }
    }

    if (showPairing) {
        Text("复制配对码到另一台设备可连接同一存档组。不同版本可各用一组。", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(input, { input = it.take(100) }, Modifier.fillMaxWidth(), enabled = canAct,
            singleLine = true, label = { Text("另一设备的配对码") })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = {
                clipboard.setText(AnnotatedString(pairing))
                status = "已复制当前配对码。"
                failed = false
            }, enabled = canAct) { Text("复制当前配对码") }
            val pasted = normalizedGalCloudPairing(input)
            MotionTextButton(onClick = {
                runCloud("正在保存配对码…") {
                    savePairing(requireNotNull(pasted))
                    input = ""
                    "已应用配对码。"
                }
            }, enabled = canAct && pasted != null) { Text("使用此配对码") }
            MotionTextButton(onClick = {
                runCloud("正在生成配对码…") {
                    savePairing(newGalCloudPairing())
                    "已建立独立配对码。"
                }
            }, enabled = canAct) { Text("新建独立配对码") }
            if (storedCode != null && storedCode != defaultCode) MotionTextButton(onClick = {
                runCloud("正在恢复默认配对…") {
                    savePairing(null)
                    "已恢复作品的默认配对。"
                }
            }, enabled = canAct) { Text("恢复默认配对") }
        }
    }

    busy?.let { label ->
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            MotionTextButton(onClick = { job?.cancel() }) { Text("取消") }
        }
    }
    if (status.isNotEmpty()) Text(status,
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall)

    listing?.let { current ->
        val visible = if (showAll) current.versions else current.versions.take(8)
        for (version in visible) {
            val time = formatInstantMillis(version.uploadedAt, "yyyy-MM-dd HH:mm:ss")
            val size = version.size?.let { " · ${galCloudSaveSize(it)}" }.orEmpty()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$time$size", style = MaterialTheme.typography.bodySmall)
                MotionTextButton(onClick = {
                    runCloud("正在下载并校验云存档…") {
                        library.withSaveOperation(game.id) { entry -> importGalCloudSave(context, entry, current, version, pairing) }
                        refreshLocal()
                        "已导入备份。选中本机备份中的「恢复」才会替换存档。"
                    }
                }, enabled = canAct) { Text("导入到本机") }
            }
        }
        if (current.versions.size > 8 && !showAll) {
            MotionTextButton(onClick = { showAll = true }) { Text("显示最近 ${current.versions.size} 个版本") }
        }
    }
}

private fun galCloudSaveSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 -> "${bytes / (1024 * 1024)} MiB"
    bytes >= 1024 -> "${bytes / 1024} KiB"
    else -> "$bytes B"
}
