package dev.mangaflow.galgame

import dev.mangaflow.ui.MangaFormField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.key as composeKey
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalCloudSaveControls(
    game: GalGame,
    library: GalGameLibrary,
    enabled: Boolean,
    allowUpload: Boolean,
    refreshLocal: suspend () -> Unit,
    backups: List<GalSaveBackup>,
    canImport: Boolean,
    showLocalBackup: (String) -> Boolean,
) {
    var expanded by remember(game.id) { mutableStateOf(false) }
    var busy by remember(game.id) { mutableStateOf<String?>(null) }
    MotionTextButton(onClick = { expanded = !expanded }, enabled = busy == null) {
        Text(if (expanded) "收起云存档" else "WebDAV 云存档")
    }
    if (!expanded) return

    val context = LocalMangaContext.current
    val webdav = remember(context) { WebDavBackupStore.get(context) }
    val config by webdav.config.collectAsState()
    val destination = config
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
    var previousCode by remember(key) { mutableStateOf<String?>(null) }
    var readRequest by remember(key) { mutableStateOf(0) }
    val pairing = storedCode ?: defaultCode
    var showPairing by remember(key) { mutableStateOf(false) }
    var input by remember(key) { mutableStateOf("") }
    var job by remember(key) { mutableStateOf<Job?>(null) }
    var status by remember(key) { mutableStateOf("") }
    var failed by remember(key) { mutableStateOf(false) }
    var listing by remember(key, pairing, config.endpoint, config.remotePath, config.username) {
        mutableStateOf<GalCloudSaveListing?>(null)
    }
    var page by remember(listing) { mutableStateOf(0) }

    LaunchedEffect(prefs, key, readRequest) {
        try {
            val saved = withContext(Dispatchers.IO) {
                normalizedGalCloudPairing(prefs.getString(key)) to normalizedGalCloudPairing(prefs.getString("previous/$key"))
            }
            storedCode = saved.first
            previousCode = saved.second
            status = ""
            failed = false
            loaded = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
            status = "无法读取本机配对码。"
        }
    }

    val canAct = loaded && enabled && busy == null
    suspend fun savePairing(value: String?) = withContext(NonCancellable) {
        val changed = (value ?: defaultCode) != pairing
        withContext(Dispatchers.IO) {
            val editor = prefs.edit()
            if (value == null) editor.remove(key) else editor.putString(key, value)
            if (changed) editor.putString("previous/$key", pairing)
            check(editor.commit()) { "无法保存配对码，请检查本机存储空间。" }
        }
        if (changed) {
            previousCode = pairing
            listing = null
            input = ""
        }
        storedCode = value
    }

    fun runCloud(label: String, writing: Boolean = false, operation: suspend () -> String) {
        if (!loaded || !enabled || busy != null) return
        busy = label
        status = ""
        failed = false
        job = scope.launch {
            try {
                status = operation()
            } catch (cancelled: CancellationException) {
                status = if (writing) "已停止等待。请先刷新本机和云端列表，核对是否已写入。" else "已取消当前操作。"
                if (writing) scope.launch { refreshLocal() }
                throw cancelled
            } catch (error: Exception) {
                failed = true
                status = galCloudFailure(error)
            } finally {
                busy = null
                job = null
            }
        }
    }

    Text("两台设备使用相同的 WebDAV 目录和配对码。导入只会新增备份，恢复前请核对游戏版本和存档格式。",
        style = MaterialTheme.typography.bodySmall)
    if (loaded) {
        val group = remember(pairing) { sha256(pairing.encodeToByteArray()).galCloudHex().take(8).uppercase() }
        Text("配对组 · $group" + if (pairing == defaultCode) " · 作品默认" else " · 自定义",
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    } else if (failed) MotionTextButton(onClick = { failed = false; readRequest++ }) { Text("重试读取配对") }
    if (game.saveFolderUri == null) Text("上传或恢复前，请先选择专用存档目录。", style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionButton(onClick = {
            runCloud("正在打包并上传当前存档…", writing = true) {
                // Keep the first used namespace addressable after metadata changes.
                if (storedCode == null) savePairing(pairing)
                try {
                    library.withSaveOperation(game) { current ->
                        uploadGalCloudSave(context, current, destination, pairing)
                    }
                    listing = null
                    "已上传新的云端版本。"
                } finally {
                    refreshLocal()
                }
            }
        }, enabled = canAct && allowUpload && game.saveFolderUri != null) { Text("上传当前存档") }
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
        Text("复制配对码到另一台设备，核对两边的配对组编号。切换后可回到上一个配对组。", style = MaterialTheme.typography.bodySmall)
        MangaFormField(input, { input = it.take(100) }, Modifier.fillMaxWidth(), enabled = canAct,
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
            }, enabled = canAct && pasted != null && pasted != pairing) { Text("使用此配对码") }
            previousCode?.takeIf { it != pairing && it != defaultCode }?.let { prior ->
                MotionTextButton(onClick = {
                    runCloud("正在切换配对…") {
                        savePairing(prior)
                        "已回到上一配对组。"
                    }
                }, enabled = canAct) { Text("回到上一配对组") }
            }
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
        val size = current.versions.size
        val pages = ((size + 7) / 8).coerceAtLeast(1)
        val index = page.coerceIn(0, pages - 1)
        val visible = current.versions.subList(index * 8, minOf(size, (index + 1) * 8))
        val local = remember(backups) {
            // The inventory is newest first, including deliberate re-downloads.
            backups.associateByFirstCloudKey()
        }
        if (size > 0) Text("云端版本 · $size 份" + if (size == 50) " · 仅列出最近 50 份" else "",
            style = MaterialTheme.typography.titleSmall)
        for (version in visible) composeKey(version.localKey) {
            val time = formatInstantMillis(version.uploadedAt, "yyyy-MM-dd HH:mm:ss")
            val amount = version.size?.let { " · ${galTransferAmount(it)}" }.orEmpty()
            val imported = local[version.localKey]
            var confirmCopy by remember(imported?.id, current.connection) { mutableStateOf(false) }
            fun download() {
                if (!canImport) return
                val confirmed = if (confirmCopy) imported?.id else null
                confirmCopy = false
                runCloud("正在下载并校验云存档…", writing = true) {
                    var reused = false
                    val item = library.withSaveOperation(game) { entry ->
                        // Recheck under the same lock as publishing the snapshot. This also
                        // handles cancellation after the atomic move but before UI refresh.
                        val existing = readGalSaveBackups(context, game.id).backups
                            .firstOrNull { it.cloudVersionKey == version.localKey }
                        if (existing != null && existing.id != confirmed) {
                            reused = true
                            existing
                        } else importGalCloudSave(context, entry, current, version, pairing)
                    }
                    refreshLocal()
                    val result = if (reused) "本机已有这份备份。" else "已导入本机。"
                    result + if (showLocalBackup(item.id)) "选择「比较与恢复」可核对版本。" else "请刷新本机备份查看。"
                }
            }
            Column(Modifier.fillMaxWidth()) {
                val latest = if (current.versions.first() == version) "最新 · " else ""
                Text("$latest$time$amount", style = MaterialTheme.typography.bodyMedium)
                if (imported == null) {
                    MotionTextButton(onClick = ::download, enabled = canAct && canImport) { Text("导入到本机") }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        Text("已导入", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        MotionTextButton(onClick = {
                            confirmCopy = false
                            if (!showLocalBackup(imported.id)) {
                                failed = true
                                status = "请刷新本机备份后再定位。"
                            }
                        }, enabled = canAct && canImport) { Text("定位本机备份") }
                        MotionTextButton(onClick = { confirmCopy = !confirmCopy }, enabled = canAct && canImport) {
                            Text(if (confirmCopy) "取消" else "重新下载")
                        }
                    }
                    if (confirmCopy) {
                        Text("将另存一份副本，已导入的备份会保留。", style = MaterialTheme.typography.bodySmall)
                        MotionTextButton(onClick = ::download, enabled = canAct && canImport) { Text("确认另存") }
                    }
                }
            }
        }
        if (pages > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            MotionTextButton(onClick = { page = index - 1 }, enabled = busy == null && index > 0) { Text("上一页") }
            Text("${index + 1} / $pages · $size 份", style = MaterialTheme.typography.labelLarge)
            MotionTextButton(onClick = { page = index + 1 }, enabled = busy == null && index + 1 < pages) { Text("下一页") }
        }
    }
}

private fun List<GalSaveBackup>.associateByFirstCloudKey(): Map<String, GalSaveBackup> = buildMap {
    for (backup in this@associateByFirstCloudKey) {
        val id = backup.cloudVersionKey ?: continue
        if (id !in this) put(id, backup)
    }
}
