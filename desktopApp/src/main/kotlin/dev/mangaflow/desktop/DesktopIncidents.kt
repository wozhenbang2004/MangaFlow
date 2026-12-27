package dev.mangaflow.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.platform.copyText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import java.nio.file.StandardCopyOption.*
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keep only the last JVM incident, without messages, thread names, paths or user data. */
internal class DesktopIncidents(private val directory: File) {
    private val file = File(directory, "last-desktop.txt")
    private val limit = 32 * 1024

    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
            record(failure)
            if (previous != null) previous.uncaughtException(thread, failure)
            else System.err.println("Kayo · " + failure.javaClass.name)
        }
    }

    @Synchronized
    fun record(failure: Throwable) {
        runCatching {
            val report = buildString {
                appendLine("Kayo " + System.getProperty("mangaflow.version", "desktop"))
                appendLine(Instant.now().toString())
                var item: Throwable? = failure
                val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
                for (index in 0 until 8) {
                    val current = item ?: break
                    if (!seen.add(current)) break
                    appendLine(current.javaClass.name)
                    for (frame in current.stackTrace.take(35)) {
                        appendLine("  ${frame.className}.${frame.methodName} · ${frame.lineNumber}")
                    }
                    item = current.cause
                }
            }
            directory.mkdirs()
            val temporary = File.createTempFile("incident-", ".tmp", directory)
            try {
                val bytes = report.toByteArray()
                var count = minOf(bytes.size, limit)
                while (count > 0 && bytes[count - 1] != 10.toByte()) count--
                temporary.outputStream().use { it.write(bytes, 0, count) }
                try {
                    Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temporary.toPath(), file.toPath(), REPLACE_EXISTING)
                }
            } finally {
                temporary.delete()
            }
        }
    }

    @Synchronized
    fun read(): String? = runCatching {
        if (!Files.isRegularFile(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return@runCatching null
        val bytes = file.inputStream().use { it.readNBytes(limit + 1) }
        if (bytes.size > limit) return@runCatching null
        val text = bytes.decodeToString(throwOnInvalidSequence = true)
        val lines = text.lineSequence().iterator()
        if (!Regex("""Kayo (?:desktop|[0-9][0-9A-Za-z.+_-]{0,59})""").matches(lines.next()))
            return@runCatching null
        Instant.parse(lines.next())
        val type = Regex("""[A-Za-z_$][A-Za-z0-9_$.<>-]{0,400}""")
        val frame = Regex("""  [A-Za-z_$][A-Za-z0-9_$.<>-]{0,420} · -?[0-9]{1,10}""")
        var causes = 0
        var frames = 0
        for (line in lines) when {
            line.isEmpty() && !lines.hasNext() -> break
            type.matches(line) && causes < 8 -> { causes++; frames = 0 }
            causes > 0 && frames < 35 && frame.matches(line) -> frames++
            else -> return@runCatching null
        }
        text.takeIf { causes > 0 }
    }.getOrNull()

    // A background worker can fail while a previous report is open. Keep the newer
    // incident visible and require a fresh action on that report.
    sealed interface Removal {
        data object Cleared : Removal
        data object Failed : Removal
        data class Replaced(val latest: String) : Removal
    }

    @Synchronized
    fun remove(displayed: String): Removal = runCatching {
        if (!file.exists()) return@runCatching Removal.Cleared
        val current = read() ?: return@runCatching Removal.Failed
        when {
            current != displayed -> Removal.Replaced(current)
            file.delete() -> Removal.Cleared
            else -> Removal.Failed
        }
    }.getOrDefault(Removal.Failed)
}

@Composable
internal fun PreviousIncident(incidents: DesktopIncidents, visible: Boolean) {
    var report by remember(incidents) { mutableStateOf<String?>(null) }
    var details by remember(incidents) { mutableStateOf(false) }
    var notice by remember(incidents) { mutableStateOf<String?>(null) }
    var clearing by remember(incidents) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(incidents) { report = withContext(Dispatchers.IO) { incidents.read() } }
    val displayed = report ?: return
    val context = LocalMangaContext.current
    var copied by remember(displayed) { mutableStateOf<Boolean?>(null) }
    if (!visible) return
    val clear: () -> Unit = {
        if (!clearing && displayed == report) {
            clearing = true
            scope.launch {
                val removed = withContext(Dispatchers.IO) { incidents.remove(displayed) }
                when (removed) {
                    DesktopIncidents.Removal.Cleared -> report = null
                    DesktopIncidents.Removal.Failed -> notice = "暂时无法清除记录，请稍后重试。"
                    is DesktopIncidents.Removal.Replaced -> {
                        report = removed.latest
                        notice = "另有一条新异常，已保留并显示最新记录。"
                    }
                }
                clearing = false
            }
        }
    }
    if (details) key(displayed) {
        AlertDialog(
            onDismissRequest = { if (!clearing) details = false },
            title = { Text("上次异常记录") },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("报告仅保存在这台电脑，包含版本、时间、异常类型和调用位置。")
                    notice?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.primary) }
                    TextButton(onClick = {
                        copied = runCatching { copyText(context, "Kayo 错误详情", displayed) }.getOrDefault(false)
                    }) {
                        Text(when (copied) {
                            true -> "已复制报告"
                            false -> "复制失败，可选中文字手动复制"
                            null -> "复制报告"
                        })
                    }
                    SelectionContainer {
                        Text(displayed, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { report = null }, enabled = !clearing) { Text("保留并关闭") } },
            dismissButton = { TextButton(onClick = clear, enabled = !clearing) { Text("清除这条记录") } },
        )
    } else {
        Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.BottomCenter) {
            Snackbar(
                modifier = Modifier.widthIn(max = 460.dp),
                action = { TextButton(onClick = { details = true }) {
                    Text("查看", color = MaterialTheme.colorScheme.inversePrimary)
                } },
                dismissAction = { TextButton(onClick = { report = null }, enabled = !clearing) {
                    Text("保留并关闭", color = MaterialTheme.colorScheme.inverseOnSurface)
                } },
            ) { Text("检测到上次运行异常") }
        }
    }
}
