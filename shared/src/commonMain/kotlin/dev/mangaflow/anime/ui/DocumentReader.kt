package dev.mangaflow.anime.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal expect fun DocumentReader(
    url: String, reload: Int, scan: Int, visible: Boolean, modifier: Modifier,
    onLink: (String) -> Unit, onSnapshot: (String) -> Unit, onStatus: (Boolean, String?) -> Unit,
    automatic: Boolean = false, onFinished: () -> Unit = {},
)
