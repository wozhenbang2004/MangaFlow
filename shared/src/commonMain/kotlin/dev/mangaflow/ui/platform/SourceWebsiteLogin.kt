package dev.mangaflow.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.mangaflow.data.sources.SourceBrowserAccount
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull

/** Only established, reviewed first-party account destinations may use this browser. */
internal enum class ReviewedSourceWebsite(val host: String) {
    NHENTAI("nhentai.net"),
    EHENTAI("forums.e-hentai.org"),
    WENKU8("www.wenku8.net");

    fun allows(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && parsed.port == 443 && parsed.host == host &&
            parsed.username.isEmpty() && parsed.password.isEmpty()
    }

    fun registrationUrl(account: SourceBrowserAccount): String? =
        account.registerUrl?.takeIf(::allows) ?: if (this == EHENTAI) "https://forums.e-hentai.org/" else null
}

internal fun SourceBrowserAccount.reviewedWebsite(): ReviewedSourceWebsite? =
    ReviewedSourceWebsite.entries.firstOrNull { it != ReviewedSourceWebsite.WENKU8 && it.allows(loginUrl) }

internal expect fun sourceWebsiteLoginSupported(): Boolean
internal expect fun wenkuWebsiteLoginSupported(): Boolean

@Composable
internal expect fun NativeSourceWebsiteLogin(
    website: ReviewedSourceWebsite,
    initialUrl: String,
    connectRequest: Int,
    onReady: (Boolean) -> Unit,
    onLoading: (Boolean) -> Unit,
    onCredential: (List<String>) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
)
