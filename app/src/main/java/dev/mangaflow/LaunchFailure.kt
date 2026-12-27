package dev.mangaflow

import android.content.Context
import android.os.Build
import android.os.Process
import android.os.Looper
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.util.AtomicFile
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.system.exitProcess

/** One private, bounded Java crash record; never uploaded automatically. */
internal object LaunchFailure {
    private const val MAX_BYTES = 64 * 1024
    private val versionLabel = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    internal val reportHeader = "$APP_DISPLAY_NAME $versionLabel"
    private var installed = false
    private var record: AtomicFile? = null
    private var acknowledgement: AtomicFile? = null
    @Volatile var recoveryReport: String? = null
        private set

    fun install(context: Context) {
        if (installed) return
        installed = true
        record = runCatching { AtomicFile(File(context.noBackupFilesDir, "last-failure.txt")) }.getOrNull()
        acknowledgement = runCatching { AtomicFile(File(context.noBackupFilesDir, "last-failure-seen.txt")) }.getOrNull()
        // Only a failure from this build gates launch. Retrying does not destroy the
        // evidence the independent launcher shortcut needs after a successful restart.
        recoveryReport = readSavedReport(context)?.takeIf { report ->
            val header = report.lineSequence().firstOrNull()
            (header == reportHeader || header == "MangaFlow $versionLabel") && !alreadySeen(report)
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
            runCatching { save(thread, failure) }
            if (previous != null) {
                previous.uncaughtException(thread, failure)
            } else {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }

    /** Read from the isolated diagnostics process without installing a second crash writer. */
    fun readSavedReport(context: Context): String? = runCatching {
        AtomicFile(File(context.noBackupFilesDir, "last-failure.txt")).openRead().use { input ->
            val bytes = ByteArray(MAX_BYTES)
            var count = 0
            while (count < bytes.size) {
                val n = input.read(bytes, count, bytes.size - count)
                if (n <= 0) break
                count += n
            }
            bytes.decodeToString(0, count).takeIf { it.isNotBlank() }?.let(::structuralReport)
        }
    }.getOrNull()

    private fun incidentKey(report: String): String? {
        val stamp = report.lineSequence().drop(1).firstOrNull()?.takeIf { it.startsWith("UTC ") }
            ?: return report.takeIf { it.isNotBlank() }?.let { "legacy\n" + it }
        return report.lineSequence().first() + "\n" + stamp
    }

    private fun alreadySeen(report: String): Boolean {
        val key = incidentKey(report) ?: return false
        return runCatching {
            acknowledgement?.openRead()?.use { input ->
                val expected = key.encodeToByteArray()
                val stored = ByteArray(expected.size)
                var count = 0
                while (count < stored.size) {
                    val n = input.read(stored, count, stored.size - count)
                    if (n <= 0) break
                    count += n
                }
                stored.size == count && stored.contentEquals(expected) && input.read() == -1
            } == true
        }.getOrDefault(false)
    }

    suspend fun retry(displayed: String) = withContext(Dispatchers.IO) {
        synchronized(this@LaunchFailure) {
            if (displayed == recoveryReport) {
                val key = incidentKey(displayed)
                val marker = acknowledgement
                if (marker != null && key != null) runCatching { write(marker, key.encodeToByteArray()) }
                // A full disk must not make recovery in this process impossible.
                recoveryReport = null
            }
        }
    }

    // Existing installations may have reports containing exception messages, thread
    // names and source paths. Rebuild their export from structural fields only.
    private fun structuralReport(raw: String): String {
        val lines = raw.lineSequence().iterator()
        val header = lines.next()
        val version = Regex("""(?:Kayo|MangaFlow) [0-9A-Za-z.+_-]{1,60} \([0-9]{1,12}\)""")
        val symbol = Regex("""[A-Za-z_$][A-Za-z0-9_$.<>-]{0,400}""")
        val stamp = Regex("""UTC [0-9T:.Z+-]{16,40}""")
        val location = Regex("""-?[0-9]{1,10}""")
        val api = Regex("""API [0-9]{1,3}\b""")
        return buildString {
            appendLine(if (header == reportHeader || version.matches(header)) header else "Kayo · 早期版本")
            var row = 0
            var afterThread = false
            for (line in lines) {
                row++
                val firstCause = afterThread
                afterThread = false
                when {
                    row == 1 && stamp.matches(line) -> appendLine(line)
                    row <= 2 && line.startsWith("Android ") -> api.find(line)?.let { appendLine(it.value) }
                    row <= 3 && line.startsWith("Thread: ") -> {
                        appendLine(if (line == "Thread: main") line else "Thread: worker")
                        afterThread = true
                    }
                    line.startsWith("  at ") -> {
                        val frame = line.removePrefix("  at ")
                        val method = frame.substringBefore('(').substringBefore(" · ")
                        if (symbol.matches(method)) {
                            val number = if (" · " in frame) frame.substringAfterLast(" · ")
                                else frame.substringAfterLast(':').substringBefore(')')
                            appendLine("  at $method" + if (location.matches(number)) " · $number" else "")
                        }
                    }
                    firstCause || line.startsWith("Caused by: ") -> {
                        val type = line.removePrefix("Caused by: ").substringBefore(':')
                        if (symbol.matches(type))
                            appendLine((if (line.startsWith("Caused by: ")) "Caused by: " else "") + type)
                    }
                }
            }
        }
    }

    @Synchronized
    private fun save(thread: Thread, failure: Throwable) {
        val output = record ?: return
        val text = buildString {
            appendLine(reportHeader)
            appendLine("UTC ${Instant.now()}")
            appendLine("Android API ${Build.VERSION.SDK_INT}")
            appendLine(if (thread === Looper.getMainLooper().thread) "Thread: main" else "Thread: worker")
            val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
            var cause: Throwable? = failure
            var count = 0
            while (count < 12) {
                val current = cause ?: break
                if (!seen.add(current)) break
                appendLine((if (count == 0) "" else "Caused by: ") + current.javaClass.name)
                current.stackTrace.take(40).forEach { frame ->
                    appendLine("  at ${frame.className}.${frame.methodName} · ${frame.lineNumber}")
                }
                cause = current.cause
                count++
            }
        }.toByteArray(Charsets.UTF_8).let { it.copyOf(minOf(it.size, MAX_BYTES)) }
        write(output, text)
    }

    private fun write(output: AtomicFile, text: ByteArray) {
        val stream = output.startWrite()
        try {
            stream.write(text)
            output.finishWrite(stream)
        } catch (failure: Throwable) {
            output.failWrite(stream)
            throw failure
        }
    }

}
