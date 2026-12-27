package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.DocumentPickerLauncher
import kotlinx.coroutines.*

internal class ImportIssue(val name: String, val message: String)
internal class ImportStatus(
    val summary: String, val detail: String, val failures: List<ImportIssue> = emptyList(), val expectedId: String? = null,
    val fraction: Float? = null,
)

/** Keep temporary picker grants only in the running batch. Retry always starts with a fresh choice. */
internal class NovelImportQueue(private val services: NovelServices, private val scope: CoroutineScope) {
    private class Request(
        val expectedId: String?, val done: (NovelBook) -> Unit, val failed: (String) -> Unit, val restoreEpoch: Long,
    )
    private var request by mutableStateOf<Request?>(null)
    private var work by mutableStateOf<Job?>(null)
    var status by mutableStateOf<ImportStatus?>(null)
        private set
    var revision by mutableIntStateOf(0)
        private set
    var repairing by mutableStateOf<String?>(null)
        private set
    var reportOpen by mutableStateOf(false)
    val running get() = work != null
    val busy get() = running || request != null

    fun choose(
        picker: DocumentPickerLauncher, expectedId: String? = null,
        failed: (String) -> Unit, done: (NovelBook) -> Unit,
    ) {
        if (busy) return
        reportOpen = false
        request = Request(expectedId, done, failed, services.library.state.value.restoreEpoch)
        try {
            picker.launch(arrayOf("application/epub+zip", "text/plain", "application/octet-stream", "*/*"))
        } catch (_: Exception) {
            request = null
            failed("无法打开文件选择器，请重试。")
        }
    }

    fun selected(uris: List<String>, repair: Boolean) {
        val owner = request ?: return
        if ((owner.expectedId != null) != repair || running) return
        request = null
        if (uris.isEmpty()) return
        if (owner.restoreEpoch != services.library.state.value.restoreEpoch)
            return owner.failed("轻小说记录已恢复，请重新选择文件。")
        if (repair && uris.size != 1) return owner.failed("请选择原来的那一本书。")
        repairing = owner.expectedId
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            work = currentCoroutineContext().job
            try {
                importFiles(uris.distinct(), owner)
            } finally {
                work = null
                repairing = null
                revision++
            }
        }
    }

    fun cancelAction(): (() -> Unit)? = work?.let { running ->
        { if (running === work) running.cancel() }
    }

    fun dismiss(expected: ImportStatus) {
        if (!running && status === expected) status = null
    }

    private suspend fun importFiles(uris: List<String>, owner: Request) {
        val repair = owner.expectedId != null
        val initial = services.library.state.value.saved.mapTo(mutableSetOf(), NovelBook::key)
        val imported = mutableSetOf<String>()
        val pending = mutableListOf<LocalNovelImport>()
        val issues = mutableListOf<ImportIssue>()
        var reused = 0
        var restored = 0
        var saved = 0
        var opened: NovelBook? = null
        var stopped = false

        suspend fun flush() {
            if (pending.isEmpty()) return
            val books = pending.map { it.book }
            novelResult { services.library.recordLocalImports(books, !repair, initial, owner.restoreEpoch) }.onSuccess {
                saved += pending.size
                restored += pending.count { it.repaired }
                reused += pending.count { it.reused }
                if (uris.size == 1) opened = books.single()
            }.onFailure {
                for (book in books) issues += ImportIssue(book.title, "副本已保存，书架写入失败。可在下载页重新加入。")
            }
            pending.clear()
        }

        try {
            services.library.awaitLoaded()
            for ((index, uri) in uris.withIndex()) {
                currentCoroutineContext().ensureActive()
                val title = if (repair) "正在恢复本地副本" else "正在导入 · ${index + 1} / ${uris.size}"
                val fraction = if (uris.size > 1) index.toFloat() / uris.size else null
                var name = "第 ${index + 1} 个文件"
                status = ImportStatus(title, "正在读取文件", fraction = fraction)
                val selected = novelResult {
                    val displayName = services.local.displayName(uri)
                    if (displayName.isNotBlank()) name = displayName.take(180)
                    status = ImportStatus(title, name, fraction = fraction)
                    // Record the result on the publisher's dispatcher before
                    // cancellation can discard the return hop to the window.
                    withContext(Dispatchers.IO) {
                        val result = services.local.importDocument(uri, displayName, owner.expectedId, imported, services::readingSnapshot)
                        if (result == null) reused++
                        else {
                            imported += result.book.id
                            pending += result
                        }
                    }
                }
                selected.onFailure { failure ->
                    // Provider exceptions can include temporary paths or content URIs.
                    val message = if (failure is IllegalStateException || failure is IllegalArgumentException)
                        failure.message?.take(180)?.takeIf { text ->
                            text.any { it in '一'..'鿿' } && "://" !in text && '/' !in text && '\\' !in text
                        } else null
                    issues += ImportIssue(name, message ?: "读取失败，请检查文件格式和访问权限，再选择原件。")
                }
                if (pending.size >= 8) withContext(NonCancellable) { flush() }
            }
        } catch (cancelled: CancellationException) {
            stopped = true
            throw cancelled
        } finally {
            withContext(NonCancellable) { flush() }
            val summary = when {
                stopped && repair -> "恢复已停止"
                stopped -> "导入已停止 · 完成 $saved 本"
                repair && reused > 0 && issues.isEmpty() -> "本地副本已核对，无需修复"
                repair && issues.isEmpty() -> "本地副本已恢复"
                repair -> "本地副本恢复失败"
                saved == 0 && issues.isNotEmpty() -> "导入失败"
                uris.size == 1 && reused > 0 -> "文件相同，已沿用本地副本"
                uris.size == 1 && restored > 0 -> "已修复本地副本"
                else -> "导入完成 · $saved 本"
            }
            val detail = listOfNotNull(
                "已修复 $restored 本".takeIf { restored > 0 },
                "复用 $reused 项".takeIf { reused > 0 },
                "${issues.size} 项失败".takeIf { issues.isNotEmpty() },
            ).joinToString(" · ")
            status = ImportStatus(summary, detail, issues.toList(), owner.expectedId ?: opened?.id)
        }
        currentCoroutineContext().ensureActive()
        if (repair && issues.isNotEmpty()) owner.failed(issues.first().message)
        opened?.let { book ->
            if (!repair && reused == 0 && restored == 0) status = null
            owner.done(book)
        }
    }
}

@Composable
internal fun NovelImportStrip(queue: NovelImportQueue, active: Boolean, modifier: Modifier = Modifier) {
    val status = queue.status ?: return
    val stop = queue.cancelAction()
    Row(modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (stop != null) {
            val fraction = status.fraction
            if (!active) Spacer(Modifier.size(18.dp))
            else if (fraction == null) MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else MotionBusyIndicator(progress = { fraction }, modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp, trackColor = MaterialTheme.colorScheme.primary.copy(alpha = .18f))
        }
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            Text(status.summary, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.primary)
            if (status.detail.isNotBlank()) Text(status.detail, style = MaterialTheme.typography.labelSmall,
                color = if (status.failures.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (stop != null) MotionTextButton(onClick = stop, enabled = active) { Text("停止") }
        else {
            if (status.failures.isNotEmpty()) MotionTextButton(
                onClick = { if (queue.status === status && !queue.busy) queue.reportOpen = true }, enabled = active,
                contentPadding = PaddingValues(horizontal = 6.dp),
            ) { Text("查看失败") }
            MotionIconButton({ queue.dismiss(status) }, Modifier.size(44.dp), enabled = active, tooltip = "收起导入结果") {
                Icon(Icons.Outlined.Close, "收起导入结果", Modifier.size(18.dp))
            }
        }
    }
}

@Composable
internal fun NovelImportReport(queue: NovelImportQueue, onChoose: (String?) -> Unit) {
    val status = queue.status ?: return
    MotionBottomSheet(onDismissRequest = { queue.reportOpen = false }, desktopCloseButton = true) { dismiss ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("导入失败 · ${status.failures.size} 项", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            MotionTextButton(onClick = {
                if (queue.status === status && queue.reportOpen) {
                    dismiss()
                    onChoose(status.expectedId)
                }
            }) { Text("重新选择") }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(status.failures) { issue ->
                Column {
                    Text(issue.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    Text(issue.message, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
