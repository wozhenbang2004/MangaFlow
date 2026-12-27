package dev.mangaflow.galgame

import dev.mangaflow.ui.motion.MotionCheckOption
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.key
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.DiscoveryHeading
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.rememberFolderPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun GalLastPlaySummary(game: GalGame, library: GalGameLibrary, enabled: Boolean) {
    val live = library.runningGame(game.id)
    if (live != null) {
        Text("本次运行 ${rememberGalElapsed(live.elapsedMillis)} · 收起窗口后继续计时",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
    if (game.id in library.failedPlaytimes) {
        val scope = rememberCoroutineScope()
        var retrying by remember(game.id) { mutableStateOf(false) }
        Text("游玩时长尚未写入，请检查剩余空间。", color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall)
        MotionTextButton(onClick = {
            retrying = true
            scope.launch {
                try {
                    if (!library.retryPlaytimes()) PlatformNotices.show("仍未写入游玩时长，请检查磁盘空间和写入权限。")
                } finally { retrying = false }
            }
        }, enabled = !retrying && enabled) { Text(if (retrying) "正在写入…" else "重试保存游玩时长") }
    } else library.lastPlayLabel(game)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

private data class GalFolderChange(val owner: GalGame, val target: String?)

private val GalSaveBackup.exitLabel: String?
    get() = processExitCode?.let { if (it == 0) "退出时自动备份" else "自动备份 · 退出码 ${it.galExitLabel()}" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalSaveControls(game: GalGame, library: GalGameLibrary, enabled: Boolean, initiallyExpanded: Boolean = false) {
    if (!galSaveBackupsAvailable) return
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    val starting = library.isStarting(game.id)
    val running = game.id in library.activeSessions || hasLiveGalHost(game.id)
    val automaticBackupRunning = running && library.activeSaveGame == game.id
    var mutating by remember(game.id) { mutableStateOf(false) }
    val allowed = enabled && !mutating && !starting && !running && library.activeSaveGame == null
    var backupsExpanded by rememberSaveable(game.id) { mutableStateOf(initiallyExpanded) }
    var folderOwner by remember(game.id) { mutableStateOf<GalGame?>(null) }
    var folderChange by remember(game.id, game.addedAt) { mutableStateOf<GalFolderChange?>(null) }
    var importOwner by remember(game.id) { mutableStateOf<GalGame?>(null) }
    var exportOwner by remember(game.id) { mutableStateOf<Pair<GalGame, String>?>(null) }
    var feedback by remember(game.id) { mutableStateOf("") }
    var failed by remember(game.id) { mutableStateOf(false) }
    var inventory by remember(game.id) { mutableStateOf<GalSaveInventory?>(null) }
    var recovery by remember(game.id, game.saveFolderUri) { mutableStateOf<String?>(null) }
    var reading by remember(game.id) { mutableStateOf(false) }
    var readFailed by remember(game.id) { mutableStateOf(false) }
    var generation by remember(game.id) { mutableStateOf(0) }
    var filter by rememberSaveable(game.id) { mutableStateOf(0) }
    var page by rememberSaveable(game.id) { mutableStateOf(0) }
    var focusedBackup by remember(game.id, backupsExpanded) { mutableStateOf<String?>(null) }
    var rollbackId by remember(game.id, game.addedAt, game.saveFolderUri) { mutableStateOf<String?>(null) }
    var reveal by remember(game.id, backupsExpanded) { mutableStateOf<String?>(null) }
    suspend fun refresh() {
        val request = ++generation
        reading = true
        try {
            val fresh = library.saveBackups(game.id)
            val warning = if (game.saveFolderUri != null && !running) galSaveRecoveryWarning(context, game) else null
            if (request != generation) return
            recovery = warning
            val target = reveal?.let { id -> fresh.backups.indexOfFirst { it.id == id } } ?: -1
            if (target >= 0) {
                // Imported and pre-restore versions can land on another page after clock changes.
                filter = 0
                page = target / 6
            } else if (fresh.backups.firstOrNull()?.id != inventory?.backups?.firstOrNull()?.id) {
                if (inventory != null) {
                    filter = 0
                    page = 0
                }
            }
            inventory = fresh
            readFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A failed list read must not overwrite a successful cloud upload or import result.
            if (request == generation) readFailed = true
        } finally {
            if (request == generation) reading = false
        }
    }

    fun perform(success: String, action: suspend () -> Unit) {
        if (!allowed || mutating) return
        mutating = true
        scope.launch {
            failed = false
            feedback = ""
            try {
                try {
                    action()
                    feedback = success
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    failed = true
                    // Filesystem and document-provider exceptions can contain full paths.
                    feedback = failure.message?.takeIf { '/' !in it && '\\' !in it && "content:" !in it && "file:" !in it }
                        ?.take(175) ?: "处理存档失败，请核对目录权限、可用空间与备份完整性。"
                }
                // Even a failed replacement may have successfully published a safety snapshot.
                refresh()
            } finally {
                mutating = false
            }
        }
    }

    LaunchedEffect(game.id, game.saveFolderUri, backupsExpanded, running, automaticBackupRunning) {
        if (backupsExpanded && !automaticBackupRunning) refresh()
    }
    val folderPicker = rememberFolderPicker { uri ->
        val owner = folderOwner
        folderOwner = null
        if (uri != null && owner != null && allowed) folderChange = GalFolderChange(owner, uri)
    }
    val import = rememberGalBackupImportPicker { uri ->
        val owner = importOwner
        importOwner = null
        if (uri != null && owner != null) perform("备份已导入，当前存档未改动。请先比较，再按需确认恢复。") {
            val imported = library.importSaveBackup(owner, uri)
            filter = 0
            page = 0
            focusedBackup = imported.id
            reveal = imported.id
        }
    }
    val export = rememberGalBackupExportPicker { uri ->
        val owner = exportOwner
        exportOwner = null
        if (uri != null && owner != null) perform("备份已导出。") { library.exportSaveBackup(owner.first, owner.second, uri) }
    }

    Spacer(Modifier.height(6.dp))
    GalLastPlaySummary(game, library, enabled)
    if (game.playtimeMillis > 0L && game.showsRequest(GalRecentScope.ALL)) {
        Text("累计游玩 ${galTrackedTime(game.playtimeMillis)}", style = MaterialTheme.typography.bodySmall)
    }
    val activity = when {
        mutating -> "正在处理存档…"
        starting -> "正在启动游戏"
        automaticBackupRunning -> "正在自动备份存档"
        running && library.runningGame(game.id) == null -> "正在结算本次游玩"
        running -> "请先在游戏中存档并退出，再管理备份。"
        else -> null
    }
    if (activity != null) Text(activity, style = MaterialTheme.typography.bodySmall)
    if (!initiallyExpanded) MotionTextButton(onClick = {
        backupsExpanded = !backupsExpanded
        feedback = ""
    }, enabled = !mutating && library.activeSaveGame != game.id) { Text(if (backupsExpanded) "收起存档管理" else "管理存档") }
    if (!backupsExpanded) return
    val selectedFolder = game.saveFolderUri
    if (selectedFolder != null) Text(galFolderLabel(selectedFolder), style = MaterialTheme.typography.bodySmall)
    folderChange?.let { change ->
        val owner = change.owner
        val target = change.target
        val stale = !owner.sameSaveLink(game)
        val shared = remember(change, library.items) {
            val next = owner.copy(saveFolderUri = target)
            target != null && library.items.orEmpty().any { it.id != owner.id && next.sharesSaveTree(it) }
        }
        GalPanel(if (target == null) "解除存档关联" else "核对存档目录", { folderChange = null }, maximumWidth = 510.dp) {
            Text(owner.title, style = MaterialTheme.typography.titleMedium)
            owner.saveFolderUri?.let { Text("原目录 · ${galFolderLabel(it)}", style = MaterialTheme.typography.bodyMedium) }
            target?.let { Text("所选目录 · ${galFolderLabel(it)}", style = MaterialTheme.typography.bodyMedium) }
            Text(when {
                target == null && owner.autoSnapshotOnExit -> "同时关闭退出时自动备份。原文件和已有备份会保留。"
                target == null -> "仅解除关联，原文件和已有备份会保留。"
                owner.autoSnapshotOnExit -> "退出游戏时将自动备份所选目录。原文件不会迁移。"
                else -> "请确认这是此版本的专用存档目录。关联不会移动文件或恢复备份。"
            }, style = MaterialTheme.typography.bodySmall)
            if (shared) Text("此目录与其他版本的存档位置重叠。恢复时可能同时影响其他版本。",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            if (stale) Text("版本或存档设置已变化，请返回重新选择。", color = MaterialTheme.colorScheme.error)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionButton(onClick = { folderChange = null }) { Text("返回") }
                MotionTextButton(onClick = {
                    if (folderChange === change) {
                        folderChange = null
                        perform(if (target == null) "已解除存档关联，文件已保留。" else "已保存存档目录。") {
                            library.setSaveFolder(owner, target)
                        }
                    }
                }, enabled = allowed && !stale) { Text(if (target == null) "确认解除" else "确认关联") }
            }
        }
    }
    recovery?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        MotionTextButton(onClick = { filter = 2; page = 0 }, enabled = !reading && !mutating) { Text("查看恢复前备份") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionTextButton(onClick = { folderOwner = game; folderPicker.launch(null) }, enabled = allowed) {
            Text(if (selectedFolder == null) "选择专用存档目录" else "更换存档目录")
        }
        if (selectedFolder != null) MotionTextButton(onClick = { folderChange = GalFolderChange(game, null) },
            enabled = allowed && recovery == null && !reading) { Text("解除关联") }
        MotionTextButton(onClick = { perform("存档已备份。") { library.createSaveBackup(game) } },
            enabled = allowed && selectedFolder != null && recovery == null) { Text("备份当前存档") }
        MotionTextButton(onClick = { importOwner = game; import.launch() }, enabled = allowed) { Text("导入存档 ZIP") }
    }
    if (platformKind == PlatformKind.DESKTOP) {
        MotionCheckOption("本地进程退出时自动备份", game.autoSnapshotOnExit, enabled = allowed && selectedFolder != null) { enable ->
            perform(if (enable) "已开启退出后自动备份。" else "已关闭退出后自动备份。") {
                library.setAutoSnapshotOnExit(game, enable)
            }
        }
        library.autoSnapshotFailures[game.id]?.let { reason ->
            Text("上次自动备份失败。$reason", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (feedback.isNotBlank()) Text(feedback,
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)

    val backups = inventory?.backups.orEmpty()
    val skipped = inventory?.unreadable ?: 0
    val canSelect = allowed && !reading && !readFailed
    val counts = remember(backups) { listOf(backups.size, backups.count { it.sourceTitle != null },
        backups.count { it.preRestore }, backups.count { it.processExitCode != null }) }
    val filtered = remember(backups, filter) {
        when (filter) {
            1 -> backups.filter { it.sourceTitle != null }
            2 -> backups.filter { it.preRestore }
            3 -> backups.filter { it.processExitCode != null }
            else -> backups
        }
    }
    val pages = ((filtered.size + 5) / 6).coerceAtLeast(1)
    val current = page.coerceIn(0, pages - 1)
    val visible = remember(filtered, current) { filtered.subList(current * 6, minOf((current + 1) * 6, filtered.size)) }
    var pending by remember(game, backupsExpanded, canSelect, filter, current, inventory) { mutableStateOf<GalSaveBackup?>(null) }
    var compareId by remember(game.id, backupsExpanded) { mutableStateOf<String?>(null) }
    val reference = remember(backups, compareId) { backups.firstOrNull { it.id == compareId } }
    val latest = remember(backups) { backups.firstOrNull { it.sourceTitle == null && !it.preRestore } }

    fun showLocalBackup(id: String): Boolean {
        val index = inventory?.backups?.indexOfFirst { it.id == id } ?: -1
        if (index < 0 || readFailed || reading) return false
        pending = null
        filter = 0
        page = index / 6
        focusedBackup = id
        reveal = id
        return true
    }

    DiscoveryHeading("本机备份", detail = if (inventory == null) null else "${backups.size} 份") {
        MotionTextButton(onClick = { scope.launch { refresh() } }, enabled = !reading && !mutating && !automaticBackupRunning) {
            Text(when {
                reading -> "读取中"
                readFailed || skipped > 0 -> "重试读取"
                else -> "刷新"
            })
        }
    }
    if (readFailed) Text(if (inventory == null) "暂时无法读取备份，请重试。" else "读取失败，以下为上次结果。刷新后可继续操作。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    else if (skipped > 0) Text("另有 $skipped 份备份记录无法读取，已保留原文件。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    if (backups.isNotEmpty()) Text("导出的 ZIP 未加密，含作品名、存档文件及目录结构。请保存在私人位置。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (filter != 0 || counts[1] > 0 || counts[2] > 0 || counts[3] > 0) {
        val labels = if (filter == 3 || counts[3] > 0) listOf("全部", "导入", "恢复前", "自动")
            else listOf("全部", "导入", "恢复前")
        CollectionTabs(labels, filter, { chosen ->
            if (filter != chosen) {
                filter = chosen
                page = 0
            }
        }, Modifier.fillMaxWidth(), enabled = !mutating, counts = counts.take(labels.size), unit = "份")
    }
    if (reference != null) {
        MotionTextButton(onClick = { compareId = null }) {
            Text("取消对照 · ${formatInstantMillis(reference.createdAt, "yyyy-MM-dd HH:mm:ss")}")
        }
    }
    if (filtered.isEmpty() && inventory != null && !readFailed && !reading) {
        Text(if (filter == 0) "暂无可用备份，可备份当前目录或导入存档 ZIP。" else "此分类下暂无备份。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    for (backup in visible) key(backup.id) {
        val date = remember(backup.createdAt) { formatInstantMillis(backup.createdAt, "yyyy-MM-dd HH:mm:ss") }
        val source = backup.sourceTitle
        val empty = backup.fileCount == 0
        val details = listOfNotNull(
            backup.cloudVersionKey?.let { "云端导入 ${galCloudVersionLabel(it)}" },
            "恢复前".takeIf { backup.preRestore },
            backup.exitLabel,
            if (empty) "空目录" else "${backup.fileCount} 个文件",
            backup.payloadBytes?.let(::galTransferAmount),
        ).joinToString(" · ")
        if (focusedBackup == backup.id) {
            val requester = remember { BringIntoViewRequester() }
            LaunchedEffect(reveal) {
                if (reveal == backup.id) {
                    withFrameNanos { }
                    requester.bringIntoView()
                    if (reveal == backup.id) reveal = null
                }
            }
            Text("已定位 · $date", Modifier.bringIntoViewRequester(requester),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        } else Text(date, style = MaterialTheme.typography.titleSmall)
        Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (source != null) {
            val added = if (backup.addedAt != backup.createdAt) formatInstantMillis(backup.addedAt, "MM-dd HH:mm") + " " else ""
            Text("${added}导入自《$source》", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val label = when {
                selectedFolder == null || recovery != null -> "查看备份"
                backup.preRestore && backup.id == rollbackId -> "比较并回退"
                else -> "比较与恢复"
            }
            MotionTextButton(onClick = { pending = backup }, enabled = canSelect,
                modifier = Modifier.semantics { contentDescription = "$label · $date · $details" }) { Text(label) }
            if (backups.size > 1) MotionTextButton(onClick = {
                compareId = backup.id.takeUnless { reference == backup }
            }, enabled = canSelect, modifier = Modifier.semantics { contentDescription = "切换对照 · $date · $details" }) {
                Text(if (reference == backup) "取消对照" else "设为对照")
            }
            MotionTextButton(onClick = {
                exportOwner = game to backup.id
                val safeTitle = if (game.hidden) "" else game.title.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(60)
                val timestamp = formatInstantMillis(backup.createdAt, "yyyyMMdd-HHmmss")
                export.launch("${safeTitle.ifBlank { "galgame" }}-$timestamp.zip")
            }, enabled = canSelect, modifier = Modifier.semantics { contentDescription = "导出 ZIP · $date" }) { Text("导出 ZIP") }
        }
    }
    if (pages > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        MotionTextButton(onClick = { page = current - 1 }, enabled = !mutating && current > 0) { Text("上一页") }
        Text("${current + 1} / $pages", style = MaterialTheme.typography.labelLarge)
        MotionTextButton(onClick = { page = current + 1 }, enabled = !mutating && current + 1 < pages) { Text("下一页") }
    }
    GalCloudSaveControls(game, library, enabled = allowed, refreshLocal = ::refresh,
        allowUpload = recovery == null && !reading && !readFailed && inventory != null,
        backups = backups, canImport = canSelect && inventory != null, showLocalBackup = ::showLocalBackup,
        reviewLocal = { backup ->
            if (canSelect && !reading && !readFailed && backup in inventory?.backups.orEmpty()) pending = backup
        })

    // Imported receipts can point to a different local page or category. All entry points
    // use the same read-only comparison, explicit confirmation and inventory guard.
    val reviewed = inventory
    val backup = pending
    if (backup != null && canSelect && reviewed != null && backup in reviewed.backups) {
        val other = reference?.takeUnless { it == backup } ?: latest?.takeUnless { it == backup }
        GalCompareSaves(library, game, backup, other, other != null && other == reference, latest,
            allowRestore = selectedFolder != null && recovery == null,
            onDismiss = { pending = null }, onRestore = restore@{ comparison ->
                if (pending != backup || reviewed != inventory || mutating || reading || readFailed) return@restore
                pending = null
                perform("已恢复所选备份，原目录已另存到「恢复前」。") {
                    val safety = library.restoreSaveBackup(game, backup, reviewed, comparison)
                    rollbackId = safety.id
                    compareId = safety.id
                    focusedBackup = safety.id
                    reveal = safety.id
                }
            })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalCompareSaves(
    library: GalGameLibrary, game: GalGame, chosen: GalSaveBackup, other: GalSaveBackup?, pinned: Boolean, latest: GalSaveBackup?,
    allowRestore: Boolean, onDismiss: () -> Unit, onRestore: (GalRestoreReview) -> Unit,
) {
    val local = remember(game) { game.saveEdition() }
    var attempt by remember(game, chosen) { mutableStateOf(0) }
    var review by remember(game, chosen, allowRestore, attempt) { mutableStateOf<GalRestoreReview?>(null) }
    var problem by remember(game, chosen, allowRestore, attempt) { mutableStateOf<String?>(null) }
    val foreground = galInForeground()
    val open = remember(game, chosen, allowRestore, attempt) { mutableStateOf(true) }
    DisposableEffect(open) { onDispose { open.value = false } }
    LaunchedEffect(game, chosen, allowRestore, attempt, foreground) {
        if (!allowRestore) return@LaunchedEffect
        if (!foreground) {
            review = null
            problem = "已离开前台，请重新比较后再恢复。"
            return@LaunchedEffect
        }
        if (problem != null) return@LaunchedEffect
        try {
            review = library.compareSaveBackup(game, chosen)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = "无法核对内容。请检查目录读写权限、游戏运行状态和备份完整性。当前存档未改动。"
        }
    }
    val checked = review
    val issue = problem
    val expired by remember(library, game, checked) {
        derivedStateOf { checked != null && !library.saveReviewCurrent(game, checked.activity) }
    }
    val same = checked != null && checked.current == checked.selected
    val canReplace = foreground && allowRestore && checked != null && !same && issue == null && !expired
    val warnings = remember(game, chosen, latest, checked) {
        buildList {
            if (chosen.fileCount == 0) add("这份备份没有文件。恢复后当前文件仅保留在「恢复前」备份中。")
            else if (checked != null && (checked.current.files > 0 || checked.current.directories > 0))
                add("将替换整个存档目录，当前独有的文件和子目录只会保留在「恢复前」备份中。")
            if (checked?.activity?.peers?.isNotEmpty() == true) add("其他版本也关联了这个目录或其上下级目录，恢复可能影响它们。")
            if (chosen.sourceTitle != null && !chosen.sourceTitle.equals(game.title, ignoreCase = true))
                add("来源作品名与本机不同。")
            if (chosen.localBinding != null && chosen.localBinding != game.saveBinding())
                add("备份后游戏入口、应用版本或存档目录已变化。")
            when {
                chosen.edition?.differsFrom(local) == true -> add("运行器、引擎或应用版本与本机记录不同。")
                chosen.sourceTitle != null && chosen.edition == null -> add("导入文件没有版本信息，无法核对存档格式。")
                chosen.sourceTitle != null -> add("导入备份可能来自不同发行版，请确认存档格式兼容。")
            }
            chosen.processExitCode?.takeIf { it != 0 }?.let { code ->
                add("此备份创建于游戏进程返回 ${code.galExitLabel()} 后。文件校验无法确认游戏是否正常保存，请核对进度。")
            }
            if (chosen.payloadSha256 == null) add("旧备份没有原始校验记录。只能确认恢复时的文件与本次预览一致。")
            if (latest != null && chosen.createdAt < latest.createdAt) add("所选版本早于最近一次本机备份。")
        }
    }
    var accepted by remember(game, chosen, warnings, checked, attempt, expired) { mutableStateOf(false) }
    fun close() {
        open.value = false
        onDismiss()
    }
    GalPanel("核对存档", ::close, maximumWidth = 720.dp) {
        Text("《${game.title}》 · ${local.label}", style = MaterialTheme.typography.titleMedium)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val split = other != null && maxWidth >= 492.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val width = if (split) (maxWidth - 10.dp) / 2 else maxWidth
            @Composable
            fun Summary(item: GalSaveBackup, label: String, primary: Boolean) {
                val colors = MaterialTheme.colorScheme
                Surface(Modifier.width(width), shape = MaterialTheme.shapes.medium,
                    color = if (primary) colors.primaryContainer else colors.surfaceContainerHigh) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, style = MaterialTheme.typography.labelLarge)
                        Text(formatInstantMillis(item.createdAt, "yyyy-MM-dd HH:mm:ss"), style = MaterialTheme.typography.titleSmall)
                        val kind = when {
                            item.cloudVersionKey != null -> "云端导入 ${galCloudVersionLabel(item.cloudVersionKey)}"
                            item.sourceTitle != null -> "ZIP 导入"
                            item.preRestore -> "恢复前"
                            else -> item.exitLabel ?: "本机备份"
                        }
                        val verified = if (primary) checked?.selected else null
                        Text(listOfNotNull(kind, "${item.fileCount} 个文件", verified?.let { "${it.directories} 个子目录" },
                            (verified?.bytes ?: item.payloadBytes)?.let(::galTransferAmount))
                            .joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        item.sourceTitle?.let { Text("来自《$it》", style = MaterialTheme.typography.bodySmall) }
                        Text(item.edition?.label ?: "未记录版本", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Summary(chosen, "所选备份", true)
                if (other != null) Summary(other, if (pinned) "指定对照" else "最近本机备份", false)
            }
        }
        if (other != null) {
            val comparison = when {
                chosen.payloadSha256 == null || other.payloadSha256 == null -> "缺少内容校验记录，无法判断文件是否相同。"
                chosen.payloadSha256 == other.payloadSha256 -> "两份备份记录的文件路径和内容相同。"
                else -> "两份备份记录的文件路径或内容不同。"
            }
            Text(comparison, style = MaterialTheme.typography.bodySmall)
        }
        if (allowRestore) {
            Text("当前存档 · ${galFolderLabel(game.saveFolderUri.orEmpty())}", style = MaterialTheme.typography.bodyMedium)
            when {
                expired -> Text("游戏或共用存档目录的状态已变化，请重新比较。",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                issue != null -> Text(issue,
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                checked == null -> Text("正在只读比较当前目录与备份，关闭可取消…", style = MaterialTheme.typography.bodySmall)
                else -> {
                    Text("${checked.current.files} 个文件 · ${checked.current.directories} 个子目录 · ${galTransferAmount(checked.current.bytes)} · " +
                        if (same) "内容与所选备份一致，无需替换" else "内容或目录结构不同",
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    if (!same) {
                        val impact = if (checked.added == 0 && checked.updated == 0 && checked.removed == 0)
                            "文件一致，仅子目录结构不同。"
                        else "文件变更 · 新增 ${checked.added} · 改写 ${checked.updated} · 移除 ${checked.removed}"
                        Text(impact, style = MaterialTheme.typography.bodyMedium)
                        Text("请先退出游戏和运行器。替换前将再次校验，并另存当前目录到「恢复前」。", style = MaterialTheme.typography.bodySmall)
                        for (warning in warnings) Text(warning, color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                        if (warnings.isNotEmpty()) MotionCheckOption("已核对版本、目标目录和上述风险", accepted, enabled = true) {
                            accepted = it
                        }
                    }
                }
            }
        } else Text("如需恢复，请先选择可用的专用存档目录。", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = ::close) { Text(if (canReplace) "取消" else "关闭") }
            if (issue != null || checked != null) MotionTextButton(onClick = {
                open.value = false
                review = null
                accepted = false
                attempt++
            }, enabled = foreground) { Text("重新比较") }
            if (canReplace && checked != null) MotionButton(onClick = {
                if (open.value && review === checked && (warnings.isEmpty() || accepted) &&
                    library.saveReviewCurrent(game, checked.activity)) {
                    open.value = false
                    onRestore(checked)
                }
            }, enabled = warnings.isEmpty() || accepted) {
                Text(if (chosen.fileCount == 0) "确认恢复无文件备份" else "确认恢复所选备份")
            }
        }
    }
}
