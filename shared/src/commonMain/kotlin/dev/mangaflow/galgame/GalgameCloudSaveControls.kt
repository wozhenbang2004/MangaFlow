package dev.mangaflow.galgame

import dev.mangaflow.ui.MangaFormField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key as composeKey
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.RelayLinkController
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.storage.WebDavBackupConfig
import dev.mangaflow.storage.WebDavBackupStore
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionCheckOption
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class GalCloudAction { PAIR, LIST, UPLOAD, IMPORT }
private const val GalUploadUnconfirmed = "上传结果未确认，请先核对云端版本，避免重复上传。"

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
    reviewLocal: (GalSaveBackup) -> Unit,
) {
    var expanded by remember(game.id, game.addedAt) { mutableStateOf(false) }
    if (!expanded) {
        MotionTextButton(onClick = { expanded = true }) { Text("WebDAV 云存档") }
        return
    }

    val context = LocalMangaContext.current
    val webdav = remember(context) { WebDavBackupStore.get(context) }
    val config by webdav.config.collectAsState()
    val connectionRevision by webdav.connectionRevision.collectAsState()
    val destination = config
    val revision = connectionRevision
    // The disk inventory survives a credential change, even if a completed import's
    // caller was cancelled before the receipt reached the old account's panel.
    val inventoryScope = rememberCoroutineScope()
    val latestRefresh by rememberUpdatedState(refreshLocal)
    if (!destination.configured) {
        MotionTextButton(onClick = { expanded = false }) { Text("收起云存档") }
        Text("在设置的 WebDAV 备份中配置服务器后，即可在安卓和 Windows 间传输存档。",
            style = MaterialTheme.typography.bodySmall)
        return
    }
    val routes = remember(context) { DownloadRoutingStore.get(context) }
    val settings by routes.state.collectAsState()
    val relay by remember(context) { RelayLinkController.get(context).state }.collectAsState()
    fun currentRoute() = runCatching { routes.snapshot(DownloadCategory.WEBDAV) }.getOrNull()
    val route = remember(settings, routes, relay.grantId, relay.enabled, relay.authorized) { currentRoute() }
    // Keep snapshots, confirmations, input and coroutine lifetime together. Reading backup
    // timestamps are unrelated. Replacing a password on the same URL still ends the session.
    val binding = remember(game) { game.saveBinding() }
    val session = remember(binding, game.saveEdition(), game.hidden, game.vndbId, game.bangumiId,
        revision, destination.endpoint, destination.username, destination.remotePath, route) { Any() }
    val initialSession = remember { session }
    composeKey(session) {
        GalCloudSession(game, library, enabled, allowUpload, refreshLocal, backups, canImport, showLocalBackup,
            reviewLocal, destination, revision, route, connectionChanged = session !== initialSession,
            onCollapse = { expanded = false },
            onWriteCancelled = { inventoryScope.launch { latestRefresh() } }, current = {
                val live = webdav.config.value
                webdav.connectionRevision.value == revision && live.endpoint == destination.endpoint &&
                    live.username == destination.username && live.remotePath == destination.remotePath &&
                    currentRoute() == route
            })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalCloudSession(
    game: GalGame, library: GalGameLibrary, enabled: Boolean, allowUpload: Boolean,
    refreshLocal: suspend () -> Unit, backups: List<GalSaveBackup>, canImport: Boolean,
    showLocalBackup: (String) -> Boolean, reviewLocal: (GalSaveBackup) -> Unit,
    destination: WebDavBackupConfig, revision: Long, route: DownloadRouteSnapshot?,
    connectionChanged: Boolean, onCollapse: () -> Unit, onWriteCancelled: () -> Unit, current: () -> Boolean,
) {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val pairings = remember(context, game.id, game.addedAt) { GalCloudPairings(context, game) }
    val defaultCode = remember(game.id, game.vndbId, game.bangumiId) { defaultGalCloudPairing(game) }
    var codes by remember { mutableStateOf<GalPairingCodes?>(null) }
    var readRequest by remember { mutableStateOf(0) }
    val pairing = codes?.current ?: defaultCode
    val group = remember(pairing) { galCloudGroup(pairing) }
    var showPairing by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var networkIssue by remember { mutableStateOf(false) }
    var listing by remember(pairing) { mutableStateOf<GalCloudSaveListing?>(null) }
    var stale by remember(pairing) { mutableStateOf(false) }
    var receiptRead by remember { mutableStateOf(0) }
    var pendingUpload by remember(pairing, receiptRead) { mutableStateOf<GalPendingUpload?>(null) }
    var receiptReady by remember(pairing, receiptRead) { mutableStateOf(false) }
    var receiptFailed by remember(pairing, receiptRead) { mutableStateOf(false) }
    val foreground = galInForeground()
    val latestRefresh by rememberUpdatedState(refreshLocal)
    val latestLocate by rememberUpdatedState(showLocalBackup)
    val offline = rememberGalOffline(context)
    MotionTextButton(onClick = onCollapse, enabled = busy == null) { Text("收起云存档") }

    LaunchedEffect(pairings, readRequest) {
        try {
            codes = pairings.read()
            status = if (connectionChanged && readRequest == 0) "连接或版本已变化，原列表已清除。请重新核对配对组。" else ""
            failed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
            status = "无法读取本机配对码。"
        }
    }

    // Opening the panel only reads the local receipt. A network check always takes
    // a separate tap, even after a restart, route change or credential edit.
    LaunchedEffect(pairing, codes != null, receiptRead) {
        if (codes != null) {
            try {
                val marker = pendingGalCloudUpload(context, destination, pairing)
                currentCoroutineContext().ensureActive()
                pendingUpload = marker
                receiptReady = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                receiptFailed = true
            }
        }
    }
    val marker = pendingUpload
    val checkedPending = marker != null && !stale && listing?.checkedUpload == marker && listing?.matchedUpload == false
    val routed = route != null
    val wait = galCloudLimits.current()[revision]
    val canTransfer = routed && !offline && wait == null
    val canAct = foreground && codes != null && enabled && busy == null
    val canUpload = canAct && allowUpload && canTransfer && receiptReady && (marker == null || checkedPending) &&
        game.saveFolderUri != null
    var reviewUpload by remember(game, pairing, canUpload, listing, stale, marker) { mutableStateOf(false) }
    fun requireOwner() {
        check(current()) { "WebDAV 连接已更改，请重新读取。" }
        check(library.items.orEmpty().firstOrNull { it.id == game.id }?.sameSaveLink(game) == true) {
            "游戏版本或存档目录已变化，请重新确认恢复位置。"
        }
    }

    suspend fun checkPairing() {
        if (pairings.read() != codes || (codes?.current ?: defaultCode) != pairing) throw GalPairingChanged()
        currentCoroutineContext().ensureActive()
        requireOwner()
    }

    suspend fun savePairing(value: String?) {
        requireOwner()
        val before = codes ?: throw GalPairingChanged()
        val changed = (value ?: defaultCode) != pairing
        val next = GalPairingCodes(value, if (changed) pairing else before.previous)
        pairings.change(before, next)
        codes = next
        if (changed) {
            listing = null
            input = ""
        }
    }

    fun runCloud(label: String, action: GalCloudAction = GalCloudAction.PAIR, review: GalUploadReview? = null,
        operation: suspend () -> String) {
        if (!scope.isActive || !canAct || busy != null || codes == null || (codes?.current ?: defaultCode) != pairing) return
        if (action != GalCloudAction.PAIR && (!current() || galOffline(context) || galCloudLimits[revision] != null)) return
        if (action == GalCloudAction.UPLOAD && (!canUpload || review == null || marker != pendingUpload ||
                !library.saveReviewCurrent(game, review.activity))) return
        val transfer = if (action == GalCloudAction.PAIR) null else GalCloudTransfer(revision, route ?: return,
            acknowledged = marker.takeIf { action == GalCloudAction.UPLOAD && checkedPending }, review = review)
        val writing = action == GalCloudAction.UPLOAD || action == GalCloudAction.IMPORT
        fun receipt(): String? = when (transfer?.publication?.value) {
            GalCloudPublication.ACCEPTED -> if (action == GalCloudAction.IMPORT) "已导入本机，请刷新备份列表核对。"
                else "服务器已接收新版本，请刷新云端列表核对。"
            GalCloudPublication.UNCERTAIN -> GalUploadUnconfirmed
            else -> null
        }
        busy = label
        status = ""
        failed = false
        networkIssue = false
        val task = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                status = if (transfer == null) {
                    library.withSaveOperation(game) {
                        checkPairing()
                        operation()
                    }
                } else withContext(transfer) {
                    checkPairing()
                    operation()
                }
            } catch (cancelled: CancellationException) {
                if (action != GalCloudAction.PAIR) stale = true
                status = receipt() ?: if (writing) "已停止等待。请先刷新本机和云端列表，核对是否已写入。" else "已取消当前操作。"
                if (writing) onWriteCancelled()
                throw cancelled
            } catch (error: Exception) {
                failed = transfer?.publication?.value != GalCloudPublication.ACCEPTED
                if (action != GalCloudAction.PAIR) stale = true
                networkIssue = error is GalCloudRequestFailure && error.connectionIssue
                if (error is GalCloudRequestFailure && error.accessDenied) {
                    listing = null
                    input = ""
                }
                if (error is GalPairingChanged || !current()) {
                    codes = null
                    listing = null
                    input = ""
                }
                val outcome = receipt()
                status = when (transfer?.publication?.value) {
                    GalCloudPublication.UNCERTAIN -> listOfNotNull(galCloudFailure(error), outcome).joinToString(" ")
                    else -> outcome ?: galCloudFailure(error)
                }
                if (writing) latestRefresh()
            } finally {
                if (action == GalCloudAction.LIST || action == GalCloudAction.UPLOAD) receiptRead++
                busy = null
                job = null
            }
        }
        job = task.takeIf { transfer != null && it.isActive }
    }

    val host = remember(destination.endpoint) { destination.endpoint.toHttpUrlOrNull()?.host.orEmpty() }
    if (codes != null) {
        Text("$host · 配对组 $group" + if (pairing == defaultCode) " · 作品默认" else " · 自定义",
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    } else if (failed) MotionTextButton(onClick = { failed = false; readRequest++ }) { Text("重试读取配对") }
    Text("两台设备使用相同的 WebDAV 目录和配对码。导入只新增本机备份，比较后再决定是否恢复。",
        style = MaterialTheme.typography.bodySmall)
    if (game.saveFolderUri == null) Text("上传或恢复前，请先选择专用存档目录。", style = MaterialTheme.typography.bodySmall)
    if (!routed) Text("WebDAV 线路不可用，请在网络设置中检查授权。", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error)
    if (receiptFailed) {
        Text("无法读取本机上传记录。已暂停上传，请核对存储权限和剩余空间。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error)
        MotionTextButton(onClick = { receiptRead++ }, enabled = canAct) { Text("重读本机上传记录") }
    } else if (marker != null && busy == null) {
        val detail = when {
            status.endsWith(GalUploadUnconfirmed) -> null
            checkedPending -> "未核实相同编号与大小。请先在原站核对，重复上传会新增副本。"
            listing?.checkedUpload == marker && listing?.matchedUpload == true ->
                "云端已列出该版本，本机记录仍待清除。请检查存储权限后再次核对。"
            listing?.partialAccess == true -> "核对未完成，补齐访问权限后再查。"
            else -> "上传未确认，请联网核对原版本。"
        }
        Text(listOfNotNull(marker.summary(), detail).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionButton(onClick = {
            runCloud("正在读取云端版本…", GalCloudAction.LIST) {
                val result = listGalCloudSaves(context, pairing)
                // Keep the first used namespace addressable after metadata changes.
                if (codes?.needsPin == true && result.versions.isNotEmpty()) library.withSaveOperation(game) {
                    savePairing(pairing)
                }
                checkPairing()
                listing = result
                stale = false
                when {
                    result.partialAccess -> "部分项目被拒绝访问，仅列出可读版本。"
                    result.matchedUpload && result.checkedUpload != null ->
                        "云端已列出 ${galCloudVersionLabel(result.checkedUpload.versionKey)}，大小相符。导入时将校验内容。"
                    result.checkedUpload == null && result.versions.isEmpty() -> "未找到可读版本，请核对 WebDAV 目录和配对组。"
                    else -> ""
                }
            }
        }, enabled = canAct && canTransfer) {
            Text(if (marker != null) "核对上传结果" else if (listing == null && !stale) "读取云端版本" else "刷新云端版本")
        }
        MotionTextButton(onClick = { reviewUpload = true }, enabled = canUpload) { Text("上传当前存档") }
        MotionTextButton(onClick = {
            if (showPairing) input = ""
            showPairing = !showPairing
        }, enabled = canAct) {
            Text(if (showPairing) "收起配对" else "跨设备配对")
        }
    }

    if (reviewUpload && canUpload) GalUploadPanel(
        game, library, host, group, pairing == defaultCode, listing, stale, marker, { reviewUpload = false },
    ) { reviewed ->
        if (reviewUpload) {
            reviewUpload = false
            runCloud("正在打包、复核并上传存档…", GalCloudAction.UPLOAD, reviewed) {
                library.withSaveOperation(game, reviewed.activity) { entry ->
                    checkPairing()
                    if (galSaveRecoveryWarning(context, entry) != null)
                        throw GalCloudRequestFailure("发现未完成的存档恢复，请先核对「恢复前」备份。")
                    if (codes?.needsPin == true) savePairing(pairing)
                    checkPairing()
                    uploadGalCloudSave(context, entry, destination, pairing)
                }
                checkPairing()
                listing = null
                stale = false
                latestRefresh()
                "已上传新版本。可刷新查看云端列表。"
            }
        }
    }
    if (showPairing) {
        Text("复制配对码到另一台设备，核对组编号。仅保留上一个配对，切换不会删除云端存档。",
            style = MaterialTheme.typography.bodySmall)
        val pasted = normalizedGalCloudPairing(input)
        MangaFormField(input, { input = it.take(100) }, Modifier.fillMaxWidth(), enabled = canAct,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            isError = input.isNotBlank() && pasted == null,
            singleLine = true, label = { Text("另一设备的配对码") })
        if (input.isNotBlank()) {
            val target = remember(pasted) { pasted?.let(::galCloudGroup) }
            Text(when {
                pasted == null -> "请粘贴完整的 64 位配对码。"
                pasted == pairing -> "与当前配对组相同。"
                else -> "切换到配对组 $target"
            }, style = MaterialTheme.typography.bodySmall,
                color = if (pasted == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = {
                if (current() && (codes?.current ?: defaultCode) == pairing) {
                    failed = runCatching { clipboard.setText(AnnotatedString(pairing)) }.isFailure
                    status = if (failed) "无法写入剪贴板。" else "已复制当前配对码。"
                }
            }, enabled = canAct) { Text("复制当前配对码") }
            MotionTextButton(onClick = {
                runCloud("正在保存配对码…") {
                    savePairing(requireNotNull(pasted))
                    input = ""
                    "已应用配对码。"
                }
            }, enabled = canAct && pasted != null && pasted != pairing) { Text("使用此配对码") }
            codes?.previous?.takeIf { it != pairing && it != defaultCode }?.let { prior ->
                val priorGroup = remember(prior) { galCloudGroup(prior) }
                MotionTextButton(onClick = {
                    runCloud("正在切换配对…") {
                        savePairing(prior)
                        "已回到上一配对组。"
                    }
                }, enabled = canAct) { Text("回到上一组 · $priorGroup") }
            }
            MotionTextButton(onClick = {
                runCloud("正在生成配对码…") {
                    savePairing(newGalCloudPairing())
                    "已建立独立配对码。"
                }
            }, enabled = canAct) { Text("新建独立配对码") }
            if (pairing != defaultCode) MotionTextButton(onClick = {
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
            job?.let { task -> MotionTextButton(onClick = { task.cancel() }) { Text("取消") } }
        }
    }
    if (status.isNotEmpty()) Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall)

    if (wait != null) Text("WebDAV · ${wait.label}", style = MaterialTheme.typography.bodySmall)
    else if (offline) Text("当前离线，可核对本机副本，联网后请手动刷新。", style = MaterialTheme.typography.bodySmall)
    RecoveryHint(active = offline || networkIssue)

    listing?.takeIf { it.versions.isNotEmpty() }?.let { snapshot ->
        GalCloudVersions(game, snapshot, backups, stale, browsing = busy == null, enabled = canAct && canImport,
            canTransfer = canTransfer, review = { imported ->
            if (current() && listing === snapshot && busy == null) reviewLocal(imported)
        }, locate = { imported ->
            if (current() && listing === snapshot && busy == null && !latestLocate(imported.id)) {
                failed = true
                status = "请刷新本机备份后再定位。"
            }
        }, download = download@{ version, confirmed ->
            if (!canImport || stale || listing !== snapshot || version !in snapshot.versions) return@download
            runCloud("正在下载并校验云存档…", GalCloudAction.IMPORT) {
                var reused = false
                val item = library.withSaveOperation(game) { entry ->
                    // Recheck under the same lock as publishing. Cancellation can race the final move.
                    val existing = readGalSaveBackups(context, entry.id).backups
                        .firstOrNull { it.cloudVersionKey == version.localKey }
                    checkPairing()
                    if (confirmed != null && existing != confirmed)
                        throw GalCloudRequestFailure("本机副本已变化，请重新核对后再另存。")
                    if (existing != null && confirmed == null) {
                        reused = true
                        existing
                    } else importGalCloudSave(context, entry, snapshot, version, pairing)
                }
                latestRefresh()
                checkPairing()
                val result = if (reused) "本机已有这份备份。" else "已导入，当前存档未改动。"
                result + if (latestLocate(item.id)) "已定位本机备份。" else "请刷新本机备份查看。"
            }
        })
    }
}

private fun GalPendingUpload.summary() = "${galCloudVersionLabel(versionKey)} · " +
    "${formatInstantMillis(startedAt, "MM-dd HH:mm:ss")} · ${galTransferAmount(bytes)}"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalUploadPanel(
    game: GalGame, library: GalGameLibrary, host: String, group: String, defaultGroup: Boolean,
    listing: GalCloudSaveListing?, stale: Boolean, pending: GalPendingUpload?,
    onDismiss: () -> Unit, onConfirm: (GalUploadReview) -> Unit,
) {
    var attempt by remember(game, pending) { mutableStateOf(0) }
    var approved by remember(attempt) { mutableStateOf(false) }
    var review by remember(attempt) { mutableStateOf<GalUploadReview?>(null) }
    var failed by remember(attempt) { mutableStateOf(false) }
    val open = remember(attempt) { mutableStateOf(true) }
    DisposableEffect(open) { onDispose { open.value = false } }
    LaunchedEffect(attempt) {
        try {
            review = library.reviewSaveUpload(game)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val checked = review
    val expired by remember(library, game, checked) {
        derivedStateOf { checked != null && !library.saveReviewCurrent(game, checked.activity) }
    }
    val newest = listing?.versions?.firstOrNull()
    val folder = remember(game.saveFolderUri) {
        game.saveFolderUri?.let(::galFolderLabel)?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.substringAfterLast(':')?.takeLast(60)?.takeIf(String::isNotBlank)
    }
    fun close() {
        open.value = false
        onDismiss()
    }
    val canSend = checked != null && !expired && !failed && checked.current.files > 0 && (pending == null || approved)
    val colors = MaterialTheme.colorScheme
    val small = MaterialTheme.typography.bodySmall
    GalPanel("确认上传新版本", onDismiss = ::close, maximumWidth = 520.dp) {
        Text("《${game.title}》 · ${game.saveEdition().label}", style = MaterialTheme.typography.titleMedium)
        if (folder != null) Text("存档目录 · $folder", style = MaterialTheme.typography.bodyMedium)
        when {
            failed -> Text("无法读取存档，请确认游戏已退出、目录可读且没有未完成的恢复。", style = small, color = colors.error)
            expired -> Text("游戏或共用目录的状态已变化，请重新核对。", style = small, color = colors.error)
            checked == null -> GalLoadingLine("正在只读核对本机存档…")
            checked.current.files == 0 -> Text("目录中没有可上传的文件。", style = small, color = colors.error)
            else -> {
                Text("${checked.current.files} 个文件 · ${checked.current.directories} 个子目录 · " +
                    galTransferAmount(checked.current.bytes), style = MaterialTheme.typography.labelLarge, color = colors.primary)
                if (checked.activity.peers.isNotEmpty()) Text("存档目录与其他版本重叠，可能一并上传其他存档。",
                    color = colors.error, style = small)
            }
        }
        Text("目标 · $host · 配对组 $group", style = MaterialTheme.typography.bodyMedium)
        Text("将备份当前目录并上传独立版本，保留已有云端版本。ZIP 未加密，包含作品名、版本信息、配对码和存档文件。", style = small)
        if (defaultGroup) Text("不同发行版可能使用相同配对组，格式不同请先新建独立配对。", style = small)
        if (pending != null) {
            Text("${pending.summary()} · 未核实上次上传结果。", style = small, color = colors.error)
            MotionCheckOption("已自行核对，结束上次待确认并允许新增副本", approved,
                enabled = checked != null && !expired) { approved = it }
        } else if (stale) Text("上次传输或读取未确认，建议先返回刷新，避免重复上传。",
            color = colors.error, style = small)
        else if (newest != null) Text("上次列表中最近上传 · ${formatInstantMillis(newest.uploadedAt, "yyyy-MM-dd HH:mm:ss")}",
            style = small)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = ::close) { Text("返回") }
            if (failed || checked != null) MotionTextButton(onClick = {
                open.value = false
                attempt++
            }) { Text("重新核对") }
            MotionButton(onClick = {
                if (open.value && checked != null && review === checked && canSend &&
                    (pending == null || approved) && library.saveReviewCurrent(game, checked.activity)) {
                    open.value = false
                    onConfirm(checked)
                }
            }, enabled = canSend) { Text("确认上传") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalCloudVersions(
    game: GalGame, snapshot: GalCloudSaveListing, backups: List<GalSaveBackup>, stale: Boolean,
    browsing: Boolean, enabled: Boolean, canTransfer: Boolean, review: (GalSaveBackup) -> Unit, locate: (GalSaveBackup) -> Unit,
    download: (GalCloudSaveVersion, GalSaveBackup?) -> Unit,
) {
    // A receipt identifies this exact collection + immutable remote object. A matching
    // timestamp or ZIP length alone never implies the same game, edition or files.
    val local = remember(backups) { backups.associateByFirstCloudKey() }
    val latestFingerprint = remember(backups) {
        backups.firstOrNull { it.sourceTitle == null && !it.preRestore }?.payloadSha256
    }
    val localEdition = remember(game) { game.saveEdition() }
    val versions = snapshot.versions
    val missing = remember(local, versions) { versions.filterNot { it.localKey in local } }
    var onlyMissing by remember(snapshot) { mutableStateOf(false) }
    val filtered = if (onlyMissing) missing else versions
    val size = filtered.size
    val pages = ((size + 7) / 8).coerceAtLeast(1)
    var page by remember(snapshot, onlyMissing) { mutableStateOf(0) }
    val index = page.coerceIn(0, pages - 1)
    val visible = filtered.subList(index * 8, minOf(size, (index + 1) * 8))
    var copyRequest by remember(snapshot, index, onlyMissing, enabled, stale, backups, canTransfer) {
        mutableStateOf<GalSaveBackup?>(null)
    }
    val total = if (versions.size == 50) "最近 50 份" else "${versions.size} 份"
    Text("云端版本 · $total · 已导入 ${versions.size - missing.size} 份", style = MaterialTheme.typography.titleSmall)
    Text(if (stale) "上次列表仅供对照，请刷新后再下载。" else "按上传时间排列，导入后可核对存档时间和版本。",
        style = MaterialTheme.typography.bodySmall,
        color = if (stale) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    if (missing.size != versions.size || onlyMissing) {
        MotionCheckOption("只看未导入 · ${missing.size} 份", onlyMissing, enabled = enabled) { onlyMissing = it }
    }
    if (size == 0) Text("列表中的版本均有本机副本。", style = MaterialTheme.typography.bodyMedium)
    for (version in visible) composeKey(version.localKey) {
        val time = remember(version.uploadedAt) { formatInstantMillis(version.uploadedAt, "yyyy-MM-dd HH:mm:ss") }
        val label = galCloudVersionLabel(version.localKey)
        val amount = version.size?.let { " · ${galTransferAmount(it)}" }.orEmpty()
        val imported = local[version.localKey]
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("$label · 上传于 $time$amount", style = MaterialTheme.typography.titleSmall)
            if (imported == null) {
                MotionTextButton(onClick = { download(version, null) }, enabled = enabled && !stale && canTransfer,
                    modifier = Modifier.semantics { contentDescription = "导入到本机 · $label · $time$amount" }) { Text("导入到本机") }
            } else {
                val saved = remember(imported.createdAt) { formatInstantMillis(imported.createdAt, "yyyy-MM-dd HH:mm:ss") }
                val edition = imported.edition
                val mismatch = edition?.differsFrom(localEdition) == true ||
                    imported.sourceTitle != null && !imported.sourceTitle.equals(game.title, ignoreCase = true)
                Text("已导入 · 存档于 $saved · ${imported.fileCount} 个文件", color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
                val hint = when {
                    mismatch -> "作品名或版本不同，请核对兼容性"
                    imported.payloadSha256 == null || latestFingerprint == null -> null
                    imported.payloadSha256 == latestFingerprint -> "与最近本机备份的文件相同"
                    else -> "与最近本机备份的文件不同"
                }
                Text(listOfNotNull(edition?.label ?: "未记录版本", hint).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (mismatch) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionTextButton(onClick = { copyRequest = null; review(imported) }, enabled = enabled) { Text("核对本机副本") }
                    MotionTextButton(onClick = { copyRequest = null; locate(imported) }, enabled = enabled) { Text("定位备份") }
                    MotionTextButton(onClick = { copyRequest = imported.takeUnless { it == copyRequest } },
                        enabled = enabled && !stale && canTransfer) {
                        Text(if (copyRequest == imported) "取消另存" else "重新下载")
                    }
                }
                if (copyRequest == imported) {
                    Text("将另存一份副本，已导入的备份会保留。", style = MaterialTheme.typography.bodySmall)
                    MotionTextButton(onClick = {
                        if (copyRequest == imported) {
                            copyRequest = null
                            download(version, imported)
                        }
                    }, enabled = enabled && !stale && canTransfer) { Text("确认另存") }
                }
            }
        }
    }
    if (pages > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        MotionTextButton(onClick = { page = index - 1 }, enabled = browsing && index > 0) { Text("上一页") }
        Text("${index + 1} / $pages · $size 份", style = MaterialTheme.typography.labelLarge)
        MotionTextButton(onClick = { page = index + 1 }, enabled = browsing && index + 1 < pages) { Text("下一页") }
    }
}

private fun List<GalSaveBackup>.associateByFirstCloudKey(): Map<String, GalSaveBackup> = buildMap {
    for (backup in this@associateByFirstCloudKey) {
        val id = backup.cloudVersionKey ?: continue
        if (id !in this) put(id, backup)
    }
}
