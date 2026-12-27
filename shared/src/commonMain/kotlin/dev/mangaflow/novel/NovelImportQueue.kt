package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.cloud.DriveBook
import dev.mangaflow.anime.cloud.DriveBookFailure
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.storageBytes
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.DocumentPickerLauncher
import dev.mangaflow.ui.platform.releasePickedDocuments
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

internal class ImportIssue(val name: String, val message: String)
internal class ImportStatus(
    val summary: String, val detail: String, val failures: List<ImportIssue> = emptyList(), val expectedId: String? = null,
    val fraction: Float? = null, val fromDrive: Boolean = false, val canStop: Boolean = true,
    val installedId: String? = null, val epoch: Long? = null,
) {
    fun availableIn(library: NovelLibraryState): NovelBook? {
        if (installedId == null || library.readUnavailable || epoch != library.restoreEpoch) return null
        return library.saved.firstOrNull { it.sourceId == "local_novel" && it.id == installedId }
    }
}

internal class NovelImportResult(val receipt: ImportStatus, val opened: NovelBook?)

/** The system picker and completion callbacks belong to this workspace. Leaving the
 * page drops the callbacks, without cancelling an already confirmed application job. */
internal class NovelImportQueue(private val services: NovelServices, private val scope: CoroutineScope) {
    private class Request(
        val expectedId: String?, val done: (NovelBook) -> Unit, val failed: (String) -> Unit, val restoreEpoch: Long,
        val current: () -> Boolean,
    )
    private var request by mutableStateOf<Request?>(null)
    private val worker = services.importWorker
    val status get() = worker.status?.takeIf { it.epoch == null || it.epoch == services.library.state.value.restoreEpoch }
    val revision get() = worker.revision
    val repairing get() = worker.repairing
    private var report by mutableStateOf<ImportStatus?>(null)
    var reportOpen: Boolean
        get() = report != null && report === status && !busy
        set(value) { report = if (value) status else null }
    val running get() = worker.running
    val busy get() = running || request != null

    fun choose(
        picker: DocumentPickerLauncher, expectedId: String?, drive: DriveBook?, epoch: Long, current: () -> Boolean,
        failed: (String) -> Unit, done: (NovelBook) -> Unit,
    ) {
        if (busy || !scope.isActive || !current()) return
        reportOpen = false
        val owner = Request(expectedId, done, failed, epoch, current)
        if (drive != null) {
            submit(listOf(NovelOriginal.Drive(drive)), owner)
            return
        }
        request = owner
        try {
            picker.launch(arrayOf("application/epub+zip", "text/plain", "application/octet-stream", "*/*"))
        } catch (_: Exception) {
            request = null
            failed("无法打开文件选择器，请重试。")
        }
    }

    fun selected(uris: List<String>, repair: Boolean) {
        val owner = request
        if (owner == null || (owner.expectedId != null) != repair || !scope.isActive) {
            releasePickedDocuments(uris)
            return
        }
        request = null
        if (uris.isEmpty()) return
        if (!owner.current()) {
            releasePickedDocuments(uris)
            return
        }
        if (repair && uris.size != 1) {
            releasePickedDocuments(uris)
            return owner.failed("请选择原来的那一本书。")
        }
        submit(uris.distinct().map { NovelOriginal.Document(it) }, owner)
    }

    private fun submit(inputs: List<NovelOriginal>, owner: Request) {
        val batch = worker.start(inputs, owner.expectedId, owner.restoreEpoch)
        if (batch == null) {
            inputs.releaseDocuments()
            return owner.failed(if (running) "正在处理其他文件，请稍后重新选择。" else "轻小说记录已变化，请重新选择文件。")
        }
        scope.launch {
            val result = batch.await()
            val receipt = result.receipt
            if (status !== receipt || !owner.current() || services.library.state.value.restoreEpoch != owner.restoreEpoch)
                return@launch
            if (owner.expectedId != null && receipt.failures.isNotEmpty()) owner.failed(receipt.failures.first().message)
            result.opened?.let(owner.done)
        }
    }

    fun cancelAction() = worker.cancelAction()
    fun dismiss(expected: ImportStatus) = worker.dismiss(expected)
    fun open(expected: ImportStatus, book: NovelBook, onOpen: (NovelBook) -> Unit) {
        if (!scope.isActive || busy || status !== expected || expected.availableIn(services.library.state.value) != book) return
        worker.dismiss(expected)
        onOpen(book)
    }
}

private fun List<NovelOriginal>.releaseDocuments() {
    val uris = mapNotNull { (it as? NovelOriginal.Document)?.uri }
    if (uris.isNotEmpty()) releasePickedDocuments(uris)
}

/** One batch at a time. The process only holds input grants for the active task.
 * Results contain local edition identities and display text, never a live drive handle. */
internal class NovelImportWorker(private val services: NovelServices, private val scope: CoroutineScope) {
    private var work by mutableStateOf<Job?>(null)
    var status by mutableStateOf<ImportStatus?>(null)
        private set
    var revision by mutableIntStateOf(0)
        private set
    var repairing by mutableStateOf<String?>(null)
        private set
    val running get() = work != null

    fun start(inputs: List<NovelOriginal>, expectedId: String?, epoch: Long): Deferred<NovelImportResult>? {
        val library = services.library.state.value
        if (running || !scope.isActive || !services.library.isLoaded || library.readUnavailable ||
            library.restoreEpoch != epoch || inputs.isEmpty() ||
            inputs.size != 1 && (expectedId != null || inputs.any { it is NovelOriginal.Drive })) return null
        return scope.async(start = CoroutineStart.UNDISPATCHED) {
            val batch = currentCoroutineContext().job
            work = batch
            repairing = expectedId
            // A restore revokes the entire review, including a still-streaming original.
            // The publisher and library also check under their own locks.
            val restore = launch(start = CoroutineStart.UNDISPATCHED) {
                services.library.state.first { it.restoreEpoch != epoch || it.readUnavailable }
                batch.cancel()
            }
            try {
                importFiles(inputs, expectedId, epoch)
            } finally {
                restore.cancel()
                work = null
                repairing = null
                revision++
                inputs.releaseDocuments()
            }
        }
    }

    fun cancelAction(): (() -> Unit)? = work?.let { running ->
        {
            if (running === work && running.isActive && status?.canStop != false) {
                status = ImportStatus("正在停止导入", "正在清理临时文件", canStop = false)
                running.cancel()
            }
        }
    }

    fun dismiss(expected: ImportStatus) {
        if (!running && status === expected) status = null
    }

    private suspend fun importFiles(inputs: List<NovelOriginal>, expectedId: String?, epoch: Long): NovelImportResult {
        val drive = inputs.singleOrNull() as? NovelOriginal.Drive
        val repair = expectedId != null
        val initial = services.library.state.value.saved.mapTo(mutableSetOf(), NovelBook::key)
        val imported = mutableSetOf<String>()
        val pending = mutableListOf<LocalNovelImport>()
        val issues = mutableListOf<ImportIssue>()
        var reused = 0
        var restored = 0
        var saved = 0
        var opened: NovelBook? = null
        var stopped = false
        fun snapshot(): NovelLibraryState {
            drive?.requireCurrent()
            val state = services.readingSnapshot()
            check(state.restoreEpoch == epoch && !state.readUnavailable) { "小说记录已变化，请重新选择原件。" }
            return state
        }

        suspend fun flush() {
            if (pending.isEmpty()) return
            val books = pending.map { it.book }
            novelResult {
                services.library.recordLocalImports(books, !repair, initial, epoch) { drive?.requireCurrent() }
            }.onSuccess {
                saved += pending.size
                restored += pending.count { it.repaired }
                reused += pending.count { it.reused }
                if (inputs.size == 1) opened = books.single()
            }.onFailure {
                val reason = when {
                    it is DriveBookFailure -> "副本已保存。网盘连接已变化，未更新书架。"
                    services.library.state.value.restoreEpoch != epoch -> "副本已保存。阅读记录已恢复，未更新书架。"
                    else -> "副本已保存，书架写入失败。可在下载页重新加入。"
                }
                for (book in books) issues += ImportIssue(if (drive == null) book.title else "网盘小说", reason)
            }
            pending.clear()
        }

        try {
            services.library.awaitLoaded()
            for ((index, input) in inputs.withIndex()) {
                currentCoroutineContext().ensureActive()
                val title = when {
                    drive != null -> "正在从网盘下载 · ${storageBytes(drive.book.size)}"
                    repair -> "正在恢复本地副本"
                    else -> "正在导入 · ${index + 1} / ${inputs.size}"
                }
                val fraction = if (inputs.size > 1) index.toFloat() / inputs.size else null
                var name = "第 ${index + 1} 个文件"
                var received = false
                status = ImportStatus(title, "正在读取文件", fraction = fraction)
                val selected = novelResult {
                    check(services.library.state.value.restoreEpoch == epoch) { "小说记录已变化，请重新选择原件。" }
                    val displayName = services.local.displayName(input)
                    if (displayName.isNotBlank()) name = displayName.take(180)
                    status = ImportStatus(title, name, fraction = fraction)
                    services.local.importDocument(input, displayName, expectedId, imported, ::snapshot, onPublished = { result ->
                        if (result == null) reused++
                        else {
                            imported += result.book.id
                            pending += result
                        }
                    }) {
                        withContext(Dispatchers.Main.immediate) {
                            received = true
                            status = ImportStatus("正在校验原件和目录", name)
                        }
                    }
                }
                selected.onFailure { failure ->
                    // Never surface an HTTP exception, temporary URL or a document URI.
                    val message = when {
                        failure is DriveBookFailure -> failure.reason
                        services.library.state.value.restoreEpoch != epoch -> "阅读记录已恢复，请重新选择原件。"
                        drive != null && !received -> "网盘下载失败，请检查连接和本机可用空间，再重新选择。"
                        drive != null && repair -> "无法恢复本机副本。请核对原件、章节目录和本机可用空间。"
                        drive != null -> "无法导入，请检查 TXT 编码、EPUB 完整性和本机可用空间。"
                        failure is IllegalStateException || failure is IllegalArgumentException ->
                            failure.message?.take(180)?.takeIf { text ->
                                text.any { it in '一'..'鿿' } && "://" !in text && '/' !in text && '\\' !in text
                            }
                        else -> null
                    } ?: "读取失败，请检查文件格式和访问权限，再选择原件。"
                    issues += ImportIssue(if (drive == null) name else "网盘小说", message)
                }
                if (pending.size >= 8) withContext(NonCancellable) { flush() }
            }
        } catch (cancelled: CancellationException) {
            stopped = true
            throw cancelled
        } finally {
            if (pending.isNotEmpty()) status = ImportStatus("正在保存本机记录", "副本已就绪", canStop = false)
            withContext(NonCancellable) { flush() }
            val summary = when {
                stopped && repair && saved == 0 -> "恢复已停止"
                stopped && drive != null && saved == 0 -> "网盘导入已停止"
                stopped && saved < inputs.size -> "导入已停止 · 完成 $saved 本"
                repair && reused > 0 && issues.isEmpty() -> "本地副本已核对，无需修复"
                repair && issues.isEmpty() -> "本地副本已恢复"
                repair -> "本地副本恢复失败"
                saved == 0 && issues.isNotEmpty() -> if (drive == null) "导入失败" else "网盘导入失败"
                inputs.size == 1 && reused > 0 -> "文件相同，已沿用本地副本"
                inputs.size == 1 && restored > 0 -> "已修复本地副本"
                drive != null -> "网盘导入完成"
                else -> "导入完成 · $saved 本"
            }
            val detail = listOfNotNull(
                "已修复 $restored 本".takeIf { inputs.size > 1 && restored > 0 },
                "复用 $reused 项".takeIf { inputs.size > 1 && reused > 0 },
                "可在下载页查看本机副本".takeIf { drive != null && saved > 0 },
                "${issues.size} 项失败".takeIf { issues.isNotEmpty() },
            ).joinToString(" · ")
            val currentEpoch = services.library.state.value.restoreEpoch
            status = if (epoch != currentEpoch) ImportStatus("阅读记录已恢复", "请重新选择原件，已有副本仍在下载页。",
                epoch = currentEpoch)
            else ImportStatus(summary, detail, issues.toList(), expectedId, fromDrive = drive != null,
                installedId = opened?.id, epoch = epoch)
        }
        currentCoroutineContext().ensureActive()
        return NovelImportResult(checkNotNull(status), opened)
    }
}

@Composable
internal fun NovelImportOptions(repair: Boolean, onDismiss: () -> Unit, onDevice: () -> Unit, onDrive: () -> Unit) {
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 440.dp) { dismiss ->
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
            .padding(horizontal = 18.dp, vertical = 10.dp)) {
            NovelPanelHeading(if (repair) "选择原件" else "导入轻小说", onClose = dismiss)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                NovelToolRow(Icons.Outlined.FileOpen, "本机文件",
                    if (repair) "选择导入这本书时的原件" else "从设备选择一本或多本") {
                    if (accepts()) onDevice()
                }
                NovelToolRow(Icons.Outlined.CloudDownload, "网盘文件", "WebDAV · OpenList，每次下载一本") {
                    if (accepts()) onDrive()
                }
                Text("TXT 最多 16 MB，EPUB 最多 80 MB。" +
                    if (repair) "只有文件内容和章节位置一致才会恢复。"
                    else "相同文件只存一份。导入时可离开页面，在书架或下载页查看结果。",
                    Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun NovelImportStrip(
    queue: NovelImportQueue, active: Boolean, library: NovelLibraryState,
    onOpen: (NovelBook) -> Unit, modifier: Modifier = Modifier,
) {
    val status = queue.status ?: return
    val stop = queue.cancelAction()
    val ready by rememberUpdatedState(active)
    val book = remember(library.saved, library.restoreEpoch, library.readUnavailable, status) { status.availableIn(library) }
    val show: (() -> Unit)? = book?.let { offered ->
        { if (ready) queue.open(status, offered, onOpen) }
    }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(modifier.heightIn(min = 48.dp)) {
        val compact = maxWidth < 300.dp * scale
        ImportNotice(status, queue, stop, show, compact, active)
    }
}

@Composable
private fun ImportNotice(
    status: ImportStatus, queue: NovelImportQueue, stop: (() -> Unit)?, show: (() -> Unit)?, compact: Boolean, active: Boolean,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
        if (stop != null) {
            val fraction = status.fraction
            if (!active) Spacer(Modifier.size(18.dp))
            else if (fraction == null) MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else MotionBusyIndicator(progress = { fraction }, modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp, trackColor = MaterialTheme.colorScheme.primary.copy(alpha = .18f))
        }
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            Text(status.summary, style = MaterialTheme.typography.labelLarge, maxLines = if (compact) 2 else 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.primary)
            if (status.detail.isNotBlank()) Text(status.detail, style = MaterialTheme.typography.labelSmall,
                color = if (status.failures.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (stop != null) {
            if (status.canStop) MotionTextButton(onClick = stop, enabled = active,
                contentPadding = PaddingValues(horizontal = 6.dp)) { Text("停止") }
        } else {
            if (status.failures.isNotEmpty()) {
                val inspect: () -> Unit = { if (queue.status === status && !queue.busy) queue.reportOpen = true }
                if (compact) MotionIconButton(inspect, Modifier.size(44.dp), enabled = active, tooltip = "查看失败") {
                    Icon(Icons.Outlined.ErrorOutline, "查看失败", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                } else MotionTextButton(onClick = inspect, enabled = active,
                    contentPadding = PaddingValues(horizontal = 6.dp)) { Text("查看失败") }
            } else if (show != null) {
                if (compact) MotionIconButton(show, Modifier.size(44.dp), enabled = active, tooltip = "打开导入的小说") {
                    Icon(Icons.AutoMirrored.Outlined.MenuBook, "打开导入的小说", Modifier.size(20.dp))
                } else MotionTextButton(show, enabled = active, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("打开")
                }
            }
            MotionIconButton({ queue.dismiss(status) }, Modifier.size(44.dp), enabled = active, tooltip = "收起导入结果") {
                Icon(Icons.Outlined.Close, "收起导入结果", Modifier.size(18.dp))
            }
        }
    }
}

@Composable
internal fun NovelImportReport(queue: NovelImportQueue, onChoose: (String?, Boolean) -> Unit) {
    val status = queue.status ?: return
    MotionBottomSheet(onDismissRequest = { if (queue.status === status) queue.reportOpen = false },
        desktopWidth = 460.dp) { dismiss ->
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
            .padding(horizontal = 18.dp, vertical = 10.dp)) {
            NovelPanelHeading("导入失败 · ${status.failures.size} 项", onClose = dismiss)
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(status.failures) { issue ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(issue.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(issue.message, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            MotionTextButton(onClick = {
                if (accepts() && queue.status === status && queue.reportOpen)
                    onChoose(status.expectedId, status.fromDrive)
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (status.fromDrive) "重新选择网盘文件" else "重新选择")
            }
        }
    }
}
