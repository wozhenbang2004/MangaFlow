package dev.mangaflow.anime.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier

// iOS does not expose the JVM-backed cloud source panel.
@Composable
internal actual fun DocumentReader(
    url: String, reload: Int, scan: Int, visible: Boolean, modifier: Modifier,
    onLink: (String) -> Unit, onSnapshot: (String) -> Unit, onStatus: (Boolean, String?) -> Unit,
    automatic: Boolean, onFinished: () -> Unit,
) {
    LaunchedEffect(url) {
        onStatus(false, "当前平台暂不支持内嵌文档")
        if (automatic) onFinished()
    }
}
