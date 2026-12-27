package dev.mangaflow.reader

import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

// One SAPI session per playback. The program is constant, book text is only ever UTF-8 data
// through stdin. Never put titles, chapters or a file containing private text on the command line.
private val speechProgram = """
    ${'$'}ErrorActionPreference = 'Stop'
    Add-Type -AssemblyName System.Speech
    ${'$'}voice = New-Object System.Speech.Synthesis.SpeechSynthesizer
    try {
        ${'$'}voice.Rate = [int][Console]::ReadLine()
        ${'$'}language = [Console]::ReadLine()
        if (${'$'}language) {
            ${'$'}local = ${'$'}voice.GetInstalledVoices() | Where-Object { ${'$'}_.Enabled -and ${'$'}_.VoiceInfo.Culture.TwoLetterISOLanguageName -eq ${'$'}language } | Select-Object -First 1
            if (!${'$'}local) { [Console]::WriteLine('missing'); exit 1 }
            ${'$'}voice.SelectVoice(${'$'}local.VoiceInfo.Name)
        }
        [Console]::WriteLine('ready')
        while (${'$'}null -ne (${'$'}line = [Console]::ReadLine())) {
            ${'$'}prompt = ${'$'}voice.SpeakAsync([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String(${'$'}line)))
            [Console]::WriteLine('accepted')
            while (!${'$'}prompt.IsCompleted) { [Threading.Thread]::Sleep(35) }
            [Console]::WriteLine('done')
        }
    } finally { ${'$'}voice.Dispose() }
""".trimIndent()

internal actual suspend fun withNovelVoice(context: PlatformContext, speed: Int, language: String, session: suspend (NovelVoice) -> Unit) {
    if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true))
        throw NovelVoiceUnavailable("桌面听书目前支持 Windows")
    val shell = File(System.getenv("SystemRoot") ?: throw NovelVoiceUnavailable("未找到系统语音服务"),
        "System32/WindowsPowerShell/v1.0/powershell.exe")
    val program = Base64.getEncoder().encodeToString(speechProgram.toByteArray(Charsets.UTF_16LE))
    var process: Process? = null
    try {
        val child = withContext(Dispatchers.IO) {
            ProcessBuilder(shell.path, "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                "-EncodedCommand", program).redirectError(ProcessBuilder.Redirect.DISCARD).start().also { process = it }
        }
        val input = child.outputStream.bufferedWriter(Charsets.US_ASCII)
        val reply = child.inputStream.bufferedReader(Charsets.US_ASCII)
        suspend fun exchange(line: String?, expected: String, timeout: Long) = withContext(Dispatchers.IO) {
            if (line != null) {
                input.write(line)
                input.newLine()
                input.flush()
            }
            val result = withTimeoutOrNull(timeout) {
                while (!reply.ready()) {
                    if (!child.isAlive) throw NovelVoiceUnavailable("无法启动朗读，请检查 Windows 语音包")
                    delay(40)
                }
                reply.readLine()
            }
            if (result == "missing") throw NovelVoiceUnavailable("请在 Windows 中安装对应语言的系统语音包")
            check(result == expected)
        }
        val rate = when (speed) { -1 -> "-2"; 1 -> "2"; 2 -> "4"; else -> "0" }
        exchange("$rate\n$language", "ready", 15_000L)
        session(NovelVoice { line, onStarted ->
            exchange(Base64.getEncoder().encodeToString(line.toByteArray(Charsets.UTF_8)), "accepted", 15_000L)
            onStarted()
            exchange(null, "done", 150_000L)
        })
    } finally {
        withContext(NonCancellable + Dispatchers.IO) {
            process?.let { child ->
                runCatching { child.destroyForcibly() }
                runCatching { child.outputStream.close() }
                runCatching { child.inputStream.close() }
                runCatching { child.errorStream.close() }
                runCatching { child.waitFor(2L, TimeUnit.SECONDS) }
            }
        }
    }
}
