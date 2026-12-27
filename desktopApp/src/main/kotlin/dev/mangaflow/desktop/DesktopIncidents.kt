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
import java.nio.file.Files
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
                val seen = mutableSetOf<Throwable>()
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
                temporary.outputStream().use { it.write(bytes, 0, minOf(bytes.size, limit)) }
                Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                temporary.delete()
            }
        }
    }

    @Synchronized
    fun read(): String? = runCatching {
        file.inputStream().use { it.readNBytes(limit).decodeToString() }.takeIf { it.startsWith("Kayo ") }
    }.getOrNull()

    @Synchronized
    fun remove(displayed: String): Boolean = runCatching {
        !file.exists() || read() != displayed || file.delete()
    }.getOrDefault(false)
}

@Composable
internal fun PreviousIncident(incidents: DesktopIncidents, visible: Boolean) {
    var report by remember(incidents) { mutableStateOf<String?>(null) }
    var details by remember(incidents) { mutableStateOf(false) }
    var removalFailed by remember(incidents) { mutableStateOf(false) }
    var clearing by remember(incidents) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(incidents) { report = withContext(Dispatchers.IO) { incidents.read() } }
    val displayed = report ?: return
    if (!visible) return
    val clear: () -> Unit = {
        if (!clearing) {
            clearing = true
            scope.launch {
                val removed = withContext(Dispatchers.IO) { incidents.remove(displayed) }
                if (removed) report = null else removalFailed = true
                clearing = false
            }
        }
    }
    if (details) {
        AlertDialog(
            onDismissRequest = { details = false },
            title = { Text("上次异常记录") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("只保存在这台电脑。可选中并复制下方内容，关闭后仍会保留。")
                    if (removalFailed) Text("未能清除本机记录，请稍后重试。", color = MaterialTheme.colorScheme.error)
                    SelectionContainer {
                        Text(displayed, Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { report = null }) { Text("保留并关闭") } },
            dismissButton = { TextButton(onClick = clear, enabled = !clearing) { Text("清除记录") } },
        )
    } else {
        Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.BottomCenter) {
            Snackbar(
                modifier = Modifier.widthIn(max = 460.dp),
                action = { TextButton(onClick = { details = true }) {
                    Text("查看", color = MaterialTheme.colorScheme.inversePrimary)
                } },
                dismissAction = { TextButton(onClick = clear, enabled = !clearing) {
                    Text("清除", color = MaterialTheme.colorScheme.inverseOnSurface)
                } },
            ) { Text(if (removalFailed) "清除失败，请重试" else "检测到上次运行异常") }
        }
    }
}
