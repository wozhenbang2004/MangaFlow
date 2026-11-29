package dev.mangaflow.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

internal actual fun sourceWebsiteLoginSupported(): Boolean = false
internal actual fun wenkuWebsiteLoginSupported(): Boolean = false

@Composable
internal actual fun NativeSourceWebsiteLogin(
    website: ReviewedSourceWebsite,
    initialUrl: String,
    connectRequest: Int,
    onReady: (Boolean) -> Unit,
    onLoading: (Boolean) -> Unit,
    onCredential: (List<String>) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
) = Unit
