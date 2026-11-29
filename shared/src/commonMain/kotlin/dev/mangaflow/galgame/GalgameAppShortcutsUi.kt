package dev.mangaflow.galgame

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException

internal fun GalGame.hasGalLaunchTarget(): Boolean = folderUri != null || steamId != null ||
    platformKind == PlatformKind.ANDROID && (androidPackageName != null || pspDocumentUri != null)

@Composable
internal fun GalInstalledAppPicker(onDismiss: () -> Unit, busy: Boolean, onSelect: (GalAppShortcut) -> Unit) {
    val context = LocalMangaContext.current
    var rows by remember { mutableStateOf<List<GalAppShortcut>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var retry by remember { mutableStateOf(0) }
    LaunchedEffect(context, retry) {
        failed = false
        rows = null
        try {
            rows = readGalAppShortcuts(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val filtered = remember(rows, query) {
        val term = query.trim()
        rows.orEmpty().filter { it.title.contains(term, ignoreCase = true) || it.packageName.contains(term, ignoreCase = true) }
    }
    GalPanel("添加已安装游戏", onDismiss, dismissEnabled = !busy) {
        OutlinedTextField(query, { query = it.take(160) }, label = { Text("应用名或包名") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        when {
            failed -> MotionTextButton(onClick = { retry++ }) { Text("应用列表暂时无法读取 · 重试") }
            rows == null -> Text("正在读取本机应用…")
            filtered.isEmpty() -> Text("没有找到可启动的应用。")
            else -> for (app in filtered.take(60)) {
                MotionTextButton(onClick = { onSelect(app) }, enabled = !busy) { Text(app.title) }
                Text(app.packageName, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (filtered.size > 60) Text("输入应用名以缩小范围。", style = MaterialTheme.typography.bodySmall)
    }
}
