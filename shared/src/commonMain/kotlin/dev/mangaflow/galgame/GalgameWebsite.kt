package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.data.plugins.publicPluginUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import io.ktor.http.decodeURLPart

internal val LocalGalWebsiteOpener = staticCompositionLocalOf<(String, String) -> Boolean> { { _, _ -> false } }

internal data class GalWebsitePage(val url: String, val title: String)

internal fun galWebsiteUrl(raw: String): String? {
    val value = raw.trim()
    if (value.length !in 1..16_384 || '@' in value.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')) return null
    return runCatching { publicPluginUrl(value).toString() }.getOrNull()
}

internal fun galWebsiteFileName(url: String): String? {
    val leaf = url.toHttpUrlOrNull()?.encodedPath?.substringAfterLast('/')?.takeIf(String::isNotEmpty) ?: return null
    val name = runCatching { leaf.decodeURLPart() }.getOrNull() ?: return null
    return name.takeIf { it.substringAfterLast('.', "").lowercase() in setOf("apk", "exe", "msi", "zip", "7z", "rar") }
}

@Composable
internal expect fun GalWebsiteContent(
    url: String,
    modifier: Modifier,
    backRequest: Int,
    reloadRequest: Int,
    onState: (loading: Boolean, canGoBack: Boolean) -> Unit,
    onDownload: (url: String, fileName: String) -> Unit,
    onError: (String) -> Unit,
)

@Composable
internal fun GalWebsitePanel(
    page: GalWebsitePage,
    onDismiss: () -> Unit,
    onDownload: (GalDirectDownload) -> Unit,
    onShowDownloads: () -> Unit,
) {
    var backRequest by remember(page) { mutableStateOf(0) }
    var reloadRequest by remember(page) { mutableStateOf(0) }
    var loading by remember(page) { mutableStateOf(true) }
    var canGoBack by remember(page) { mutableStateOf(false) }
    var message by remember(page) { mutableStateOf<String?>(null) }
    var pending by remember(page) { mutableStateOf<GalDirectDownload?>(null) }
    GalPanel(page.title, onDismiss, maximumWidth = 1160.dp, scrollContent = false) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MotionTextButton(onClick = { message = null; backRequest++ }, enabled = canGoBack) { Text("网页后退") }
                MotionTextButton(onClick = { message = null; reloadRequest++ }) { Text("刷新") }
                MotionTextButton(onClick = onShowDownloads) { Text("游戏下载") }
            }
            if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            pending?.let { item ->
                Text(item.fileName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionButton(onClick = {
                        onDownload(item)
                        pending = null
                        message = "已加入${item.platform.title}游戏下载。"
                    }) { Text("下载") }
                    MotionTextButton(onClick = { pending = null }) { Text("取消") }
                }
            }
            GalWebsiteContent(page.url, Modifier.fillMaxWidth().weight(1f), backRequest, reloadRequest,
                onState = { active, back -> loading = active; canGoBack = back },
                onDownload = { raw, file ->
                    val url = galWebsiteUrl(raw)
                    val platform = galNamedResourcePlatform(file)
                    val item = if (url == null || platform == null) null else GalDirectDownload(
                        file, url, file, platform,
                        keyHint = "galgame-web/${url.substringBefore('?').substringBefore('#')}/$file",
                    ).takeIf(GalDirectDownload::isUsable)
                    if (item == null) {
                        message = "此文件未能确认适用于当前设备。"
                    } else if (pending == null) {
                        message = null
                        pending = item
                    }
                },
                onError = { loading = false; message = it })
        }
    }
}
