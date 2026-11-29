package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sun.jna.platform.win32.Kernel32Util
import com.sun.jna.platform.win32.WinBase
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.rememberOpenDocumentPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

private const val TOOL_PREFERENCES = "galgame_device_tools_v1"
private const val LUNA_TRANSLATOR_KEY = "luna_translator"
private const val LUNA_TRANSLATOR_EXE = "LunaTranslator.exe"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal actual fun GalTranslationControls(game: GalGame, enabled: Boolean) {
    if (!galPlatformAvailable) return
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    var localLauncher by remember(context) { mutableStateOf<Path?>(null) }
    var busy by remember(context) { mutableStateOf(true) }

    LaunchedEffect(context) {
        try {
            localLauncher = withContext(Dispatchers.IO) {
                findLunaTranslator(preferences(context, TOOL_PREFERENCES).getString(LUNA_TRANSLATOR_KEY))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PlatformNotices.show("无法读取本机翻译器设置。")
        } finally {
            busy = false
        }
    }

    fun operate(action: suspend () -> Unit) {
        if (!enabled || busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                PlatformNotices.show(failure.message?.take(100) ?: "LunaTranslator 操作失败。")
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberOpenDocumentPicker { uri ->
        if (uri != null) operate {
            localLauncher = withContext(Dispatchers.IO) {
                val launcher = requireNotNull(findLunaTranslator(uri)) { "请选择本机的 $LUNA_TRANSLATOR_EXE。" }
                preferences(context, TOOL_PREFERENCES).edit().putString(LUNA_TRANSLATOR_KEY, launcher.toUri().toString()).apply()
                launcher
            }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("游戏翻译", style = MaterialTheme.typography.titleSmall)
        val launcher = localLauncher
        if (launcher != null) {
            Text(launcher.toString(), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text("在 LunaTranslator 中选择《${game.title}》的游戏窗口。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (launcher != null) {
                MotionButton(enabled = enabled && !busy, onClick = {
                    operate {
                        withContext(Dispatchers.IO) { openLunaTranslator(launcher) }
                        PlatformNotices.show("已启动 LunaTranslator。")
                    }
                }) { Text("打开 LunaTranslator") }
            }
            MotionTextButton(enabled = enabled && !busy, onClick = { picker.launch(null) }) {
                Text(if (launcher == null) "选择 LunaTranslator.exe" else "更换位置")
            }
            if (launcher != null) {
                MotionTextButton(enabled = enabled && !busy, onClick = {
                    operate {
                        withContext(Dispatchers.IO) {
                            preferences(context, TOOL_PREFERENCES).edit().remove(LUNA_TRANSLATOR_KEY).apply()
                        }
                        localLauncher = null
                    }
                }) { Text("解除关联") }
            }
        }
    }
}

private fun findLunaTranslator(raw: String?): Path? = runCatching {
    val uri = raw?.let(::URI) ?: return null
    if (uri.scheme != "file" || uri.isOpaque || uri.authority != null || uri.query != null || uri.fragment != null) return null
    val requested = Path.of(uri)
    if (!requested.onLocalVolume() || !Files.isRegularFile(requested, NOFOLLOW_LINKS)) return null
    val real = requested.toRealPath()
    real.takeIf {
        it.onLocalVolume() && it.fileName.toString().equals(LUNA_TRANSLATOR_EXE, ignoreCase = true) &&
            Files.isReadable(it) && isWindowsProgram(it)
    }
}.getOrNull()

private fun Path.onLocalVolume(): Boolean {
    val drive = root?.toString() ?: return false
    if (drive.length != 3 || drive[1] != ':') return false
    return Kernel32Util.getDriveType(drive) in setOf(WinBase.DRIVE_FIXED, WinBase.DRIVE_REMOVABLE, WinBase.DRIVE_RAMDISK)
}

private fun isWindowsProgram(path: Path): Boolean = RandomAccessFile(path.toFile(), "r").use { file ->
    if (file.length() < 64 || file.readUnsignedShort() != 0x4d5a) return@use false
    file.seek(0x3c)
    val header = Integer.toUnsignedLong(Integer.reverseBytes(file.readInt()))
    if (header < 64 || header > file.length() - 4) return@use false
    file.seek(header)
    file.readInt() == 0x50450000
}

private fun openLunaTranslator(launcher: Path) {
    val executable = checkNotNull(findLunaTranslator(launcher.toUri().toString())) {
        "找不到原来的 LunaTranslator.exe，请重新选择。"
    }
    try {
        ProcessBuilder(executable.toString()).directory(executable.parent.toFile())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    } catch (failure: IOException) {
        throw IllegalStateException("无法启动 LunaTranslator，请检查安装目录。", failure)
    } catch (failure: SecurityException) {
        throw IllegalStateException("Windows 未授予启动 LunaTranslator 的权限。", failure)
    }
}
