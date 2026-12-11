package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier

@Composable
internal actual fun GalWebsiteContent(
    url: String,
    modifier: Modifier,
    backRequest: Int,
    reloadRequest: Int,
    onState: (loading: Boolean, canGoBack: Boolean) -> Unit,
    onDownload: (url: String, fileName: String, session: GalWebsiteDownloadSession?) -> Unit,
    onError: (String) -> Unit,
    media: WebsiteMedia,
    allowPage: (String) -> Boolean,
) {
    LaunchedEffect(url) { onError("此设备暂未提供 Galgame 网页。") }
}
