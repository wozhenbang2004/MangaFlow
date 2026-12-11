package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.*
import dev.mangaflow.anime.cloud.*
import dev.mangaflow.platform.formatDecimal
import dev.mangaflow.ui.*
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.*

internal fun ShareHint.transferAccounts(accounts: List<CloudAccount>): List<CloudAccount> = when (route()) {
    ShareRoute.QUARK -> if (quarkShareAvailable) accounts.filter { !it.kind.nativeApi && it.importDir.isNotBlank() } else emptyList()
    ShareRoute.ONEDRIVE -> accounts.filter { it.kind == CloudKind.ONEDRIVE && it.importDir.isNotBlank() }
    ShareRoute.VIDEO -> accounts.filter {
        it.importDir.isNotBlank() && (it.kind == CloudKind.PAN123 || !it.kind.nativeApi && it.username.isNotBlank())
    }
    null -> emptyList()
}

@Composable
internal fun ColumnScope.ShareTransferPane(
    media: CloudMedia, detail: AnimeDetail, focus: AnimeEpisode?, hint: ShareHint,
    accounts: List<CloudAccount>, navigation: CloudNavigation, visible: Boolean, select: (MediaAsset) -> Unit,
    showMatches: () -> Unit, play: (AnimeEpisode, MediaAsset) -> Unit,
) {
    val route = hint.route() ?: return
    val quark = route == ShareRoute.QUARK
    val choices = hint.transferAccounts(accounts)
    var chosen by remember(hint) { mutableStateOf<String?>(null) }
    val account = choices.firstOrNull { it.id == chosen } ?: choices.firstOrNull()
    if (account == null) {
        AnimeMessage("暂时无法转存这个资源")
        return
    }
    if (choices.size > 1) AnimeChoiceStrip(choices.map { it.label }, choices.indexOf(account),
        { chosen = choices[it].id })
    key(hint, account) {
        val destination = account.importDir
        val mount = "/" + destination.trimStart('/').substringBefore('/')
        val address = destination.trim().trimEnd('/').ifBlank { "/" }
        val transfers = media.transfers
        var target by remember(mount, destination) { mutableStateOf<QuarkShareTarget?>(null) }
        val id = remember(address, target) { transfers.key(account, hint, target?.destination ?: address, target) }
        val states by transfers.states.collectAsStateWithLifecycle()
        val status = states[id]
        val streaming = route == ShareRoute.VIDEO && !account.kind.nativeApi
        val canUpload = remember(account) { !streaming || runCatching {
            CloudCapability.REMOTE_IMPORT in media.accounts.provider(account.id).capabilities
        }.getOrDefault(false) }
        var lostReceipt by remember(id, status) { mutableStateOf(transfers.uncertain(id)) }
        val scope = rememberCoroutineScope()
        var busy by remember { mutableStateOf(false) }
        val running = busy || status is TransferState.Running
        var error by remember { mutableStateOf<String?>(null) }
        var preview by remember(mount, destination) { mutableStateOf<RemoteMedia?>(null) }
        var rememberChoice by remember(mount, destination) { mutableStateOf(false) }
        var confirmedOwner by remember(mount, destination) { mutableStateOf(false) }
        var playRequested by remember(id) { mutableStateOf(false) }
        val directory = preview?.size == -1L
        val prepared = preview != null || target != null
        val approved = !directory && (!quark || target != null) && transfers.approved(account, hint, target)

        fun perform(action: suspend () -> Unit) {
            if (running) return
            busy = true
            error = null
            scope.launch {
                try { action() }
                catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) { error = failure.driveMessage() }
                finally { busy = false }
            }
        }
        fun start(file: RemoteMedia?, verified: QuarkShareTarget?) {
            if (rememberChoice && file?.size != -1L) transfers.approve(account, hint, verified)
            if (verified != null) transfers.start(account, hint, verified)
            else {
                playRequested = focus != null && file?.size != -1L
                transfers.start(account, hint, checkNotNull(file))
            }
        }
        fun inspect() = perform {
            if (quark) {
                val verified = inspectQuarkShare(account, mount.trim(), destination.trim())
                target = verified
                val job = transfers.key(account, hint, verified.destination, verified)
                if (transfers.approved(account, hint, verified) && transfers.states.value[job] == null)
                    start(null, verified)
            } else {
                val file = transfers.inspect(account, hint)
                preview = file
                if (file.size >= 0L && transfers.approved(account, hint)) start(file, null)
            }
        }
        fun browse() {
            navigation.folder = DriveFolder(account, target?.destination ?: address)
        }
        val result = status as? TransferState.Ready
        val files = result?.files.orEmpty()
        var assets by remember(result) { mutableStateOf<List<MediaAsset>>(emptyList()) }
        LaunchedEffect(result, focus?.id, visible) {
            if (!visible || result == null) return@LaunchedEffect
            assets = withContext(Dispatchers.Default) { DriveMatching(detail).match(files, emptySet()) { true } }
            if (navigation.transfer !== hint || navigation.selected != null || navigation.folder != null || media.account(account.id) != account) return@LaunchedEffect
            val single = assets.singleOrNull()
            if (!quark && playRequested && focus != null && single != null &&
                single.confidence == Confidence.HIGH && single.episodeId == focus.id) {
                playRequested = false
                play(focus, single)
            }
        }
        AnimeScrollableList(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AnimeSectionTitle(hint.label.ifBlank { hint.host }, hint.host + " → " + account.label)
                    if (result == null) AnimeQuietLabel("保存到 ${account.label}")
                    if (result == null && !running) {
                        AnimeQuietLabel(when (route) {
                            ShareRoute.QUARK -> "使用 WSL 中已登录的夸克官方工具转存整个分享，可能包含其他文件。"
                            ShareRoute.ONEDRIVE -> "检查时会把分享地址交给 Microsoft。复制后，账号可能保留对原分享的访问权限。"
                            ShareRoute.VIDEO -> if (streaming) "视频将经本机传到网盘，消耗上下行流量。请保持漫流运行。"
                                else "先从来源读取视频头。确认转存后，123 云盘会收到完整直链，请只使用有权分享的地址。"
                        })
                    }
                    preview?.let { file ->
                        Text(file.fileName, style = MaterialTheme.typography.titleSmall)
                        AnimeQuietLabel(if (directory) "将复制整个目录，包括非视频文件。"
                            else formatDecimal(file.size / 1048576.0, 1) + " MiB")
                    }
                    target?.let { verified ->
                        Text("夸克账号 " + verified.owner, style = MaterialTheme.typography.titleSmall)
                        verified.notice?.let { AnimeQuietLabel(it) }
                        if (!approved && result == null) SettingsToggle("我确认挂载对应此夸克账号",
                            confirmedOwner, Icons.Outlined.CloudSync, !running) { confirmedOwner = it }
                    }
                    if (prepared && !approved && !directory && result == null && !running) {
                        SettingsToggle("下次点选同一来源时自动转存", rememberChoice,
                            Icons.Outlined.CloudSync, true) { rememberChoice = it }
                        if (rememberChoice) AnimeQuietLabel("仅对当前账号、域名和目录生效，可在账号中取消。"
                            + if (quark) "夸克分享将整份保存。" else "整目录仍需确认。")
                    }
                    val problem = error ?: (status as? TransferState.Interrupted)?.message
                    if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                    when {
                        running -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                            val percent = (status as? TransferState.Running)?.percent
                            Text(when {
                                busy -> "正在核对"
                                percent == null -> "等待网盘确认"
                                else -> "正在转存 " + formatDecimal(percent, 1) + "%"
                            }, style = MaterialTheme.typography.bodySmall)
                        }
                        result != null -> {
                            AnimeQuietLabel(if (result.reused) "已找到上次转存" else "网盘已确认转存")
                            result.notice?.let { AnimeQuietLabel(it) }
                            if (quark) AnimeQuietLabel(if (files.isEmpty()) "挂载尚无可确认的新文件，请稍后刷新。"
                                else "以下是目录变化候选，请核对属于本次分享的文件或目录。")
                            Row {
                                MotionTextButton(::browse) { Text("查看目录") }
                                target?.let { verified ->
                                    MotionTextButton({ transfers.start(account, hint, verified, readOnly = true) }) {
                                        Text("刷新挂载")
                                    }
                                }
                            }
                        }
                        status is TransferState.Interrupted && status.submitted ->
                            MotionButton({ transfers.resume(account, id) }) { Text("查询原任务") }
                        lostReceipt -> {
                            AnimeQuietLabel("未收到上次提交回执。请先核对网盘目录和任务，避免重复转存。")
                            MotionTextButton(::browse) { Text("查看目录") }
                            MotionTextButton({
                                transfers.checkedDestination(account, id)
                                lostReceipt = false
                                preview = null
                                rememberChoice = false
                            }) { Text("已确认未转存，清除本次记录") }
                        }
                        !canUpload -> AnimeQuietLabel("当前网盘无法接收转存")
                        !prepared -> MotionButton(::inspect, Modifier.fillMaxWidth(), destination.isNotBlank()) {
                            Text(when {
                                quark && transfers.approvedForAnyLink(account) -> "核对账号并按授权转存整个分享"
                                quark -> "核对夸克账号及转存授权"
                                approved -> "按已授权设置转存视频"
                                else -> "检查分享"
                            })
                        }
                        else -> MotionButton({ start(preview, target) }, Modifier.fillMaxWidth(), !quark || confirmedOwner || approved) {
                            Text(when {
                                quark -> "确认转存整个分享"
                                directory -> "确认转存整个目录"
                                focus != null -> "转存并播放匹配的本集"
                                else -> "确认转存"
                            })
                        }
                    }
                }
            }
            items(files.filter { it.directory }, key = { it.key }) { file ->
                AnimePaneChoice(file.name, false, { perform {
                    media.discovery.addFolder(detail, account.id, file.path)
                    showMatches()
                } }, icon = Icons.Outlined.Folder, detail = "将此目录与本作匹配", enabled = !running)
            }
            items(assets, key = { it.file.key }) { file ->
                AnimePaneChoice(file.file.name, false, { select(file) }, icon = Icons.Outlined.PlayCircle, detail = "核对集数并播放")
            }
        }
    }
}
