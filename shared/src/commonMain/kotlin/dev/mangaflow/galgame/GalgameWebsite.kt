package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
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
import dev.mangaflow.ui.motion.MotionBusyIndicator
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

internal enum class WebsiteMedia(val extensions: Set<String>) {
    GAME(setOf("apk", "exe", "msi", "zip", "7z", "rar")),
    ANIME(setOf("mp4", "m4v", "mkv", "webm", "ts", "mov")),
    QUARK_LOGIN(emptySet()),
}

internal fun galWebsiteFileName(url: String, media: WebsiteMedia = WebsiteMedia.GAME): String? {
    val leaf = url.toHttpUrlOrNull()?.encodedPath?.substringAfterLast('/')?.takeIf(String::isNotEmpty) ?: return null
    val name = runCatching { leaf.decodeURLPart() }.getOrNull() ?: return null
    return name.takeIf { it.substringAfterLast('.', "").lowercase() in media.extensions }
}

/** Only accompanies the user's confirmed download of one exact HTTPS address. */
internal class GalWebsiteDownloadSession private constructor(
    private val requestUrl: String,
    private val referer: String?,
    private val cookie: String?,
    private val userAgent: String?,
) {
    fun headersFor(address: String): Map<String, String> {
        if (galWebsiteRequestUrl(address) != requestUrl) return emptyMap()
        return buildMap {
            referer?.let { put("Referer", it) }
            cookie?.let { put("Cookie", it) }
            userAgent?.let { put("User-Agent", it) }
        }
    }

    override fun toString(): String = "GalWebsiteDownloadSession"

    companion object {
        fun capture(
            page: String?,
            address: String,
            userAgent: String?,
            readCookie: (String) -> String?,
        ): GalWebsiteDownloadSession? {
            val pageUrl = page?.let(::galWebsiteRequestUrl)?.toHttpUrlOrNull() ?: return null
            val requestUrl = galWebsiteRequestUrl(address) ?: return null
            val target = requestUrl.toHttpUrlOrNull() ?: return null
            if (target.host != pageUrl.host || target.port != pageUrl.port) return null

            val referer = pageUrl.toString().substringBefore('?').safeGalWebsiteHeader(2048)
            val cookie = runCatching { readCookie(requestUrl) }.getOrNull().safeGalWebsiteHeader(8192)
            val agent = userAgent.safeGalWebsiteHeader(1024)
            return GalWebsiteDownloadSession(requestUrl, referer, cookie, agent)
        }
    }
}

private fun galWebsiteRequestUrl(value: String): String? = galWebsiteUrl(value)?.substringBefore('#')

private fun String?.safeGalWebsiteHeader(limit: Int): String? =
    this?.takeIf { it.length in 1..limit && it.isNotBlank() && it.all { c -> c in ' '..'~' } }

// One navigation in the current website session, with the captured request identity retained.
internal class WebsiteNavigation(val url: String)

internal expect fun quarkWebLoginSupported(): Boolean

@Composable
internal expect fun GalWebsiteContent(
    url: String,
    modifier: Modifier,
    backRequest: Int,
    reloadRequest: Int,
    onState: (loading: Boolean, canGoBack: Boolean) -> Unit,
    onDownload: (url: String, fileName: String, session: GalWebsiteDownloadSession?) -> Unit,
    onError: (String) -> Unit,
    media: WebsiteMedia = WebsiteMedia.GAME,
    allowPage: (String) -> Boolean = { true },
    navigation: WebsiteNavigation? = null,
    onPage: (String) -> Unit = {},
    onQuarkLogin: (String) -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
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
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MotionTextButton(onClick = { message = null; backRequest++ }, enabled = canGoBack) { Text("网页后退") }
                MotionTextButton(onClick = { message = null; reloadRequest++ }) {
                    if (loading) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("刷新")
                }
                MotionTextButton(onClick = onShowDownloads) { Text("游戏下载") }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            pending?.let { item ->
                Text(item.fileName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionButton(onClick = {
                        onDownload(item)
                        pending = null
                        message = "请在「游戏下载」中核对${item.platform.title}文件和进度。"
                    }) { Text("下载") }
                    MotionTextButton(onClick = { pending = null }) { Text("取消") }
                }
            }
            GalWebsiteContent(page.url, Modifier.fillMaxWidth().weight(1f), backRequest, reloadRequest,
                onState = { active, back -> loading = active; canGoBack = back },
                onDownload = { raw, file, session ->
                    val url = galWebsiteUrl(raw)
                    val platform = galNamedResourcePlatform(file)
                    val item = if (url == null || platform == null) null else GalDirectDownload(
                        file, url, file, platform,
                        keyHint = galWebReceiptKey("galgame-web/${url.substringBefore('#')}/$file"),
                        webSession = session,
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
