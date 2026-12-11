package dev.mangaflow.galgame

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Message
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.ClientCertRequest
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.mangaflow.anime.cloud.QuarkWebApi
import dev.mangaflow.platform.randomUuid
import kotlinx.coroutines.delay
import java.io.ByteArrayInputStream

private const val GalWebsiteProfile = "kayo-galgame-web"
private const val QuarkLoginProfilePrefix = "kayo-quark-login-"

internal actual fun quarkWebLoginSupported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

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
    navigation: WebsiteNavigation?,
    onPage: (String) -> Unit,
    onQuarkLogin: (String) -> Unit,
) {
    val state = rememberUpdatedState(onState)
    val download = rememberUpdatedState(onDownload)
    val error = rememberUpdatedState(onError)
    val allowed = rememberUpdatedState(allowPage)
    val page = rememberUpdatedState(onPage)
    val login = rememberUpdatedState(onQuarkLogin)
    val initialUrl = remember(url) { galWebsiteUrl(url)?.takeIf(allowPage) }
    if (initialUrl == null) {
        Box(modifier)
        LaunchedEffect(url) {
            state.value(false, false)
            error.value("网页地址无效，请使用公开 HTTPS 链接。")
        }
        return
    }

    val session = remember(initialUrl, media) {
        AndroidGalWebsiteSession(
            initialUrl, backRequest, reloadRequest, media, { allowed.value(it) }, { page.value(it) },
            { loading, back -> state.value(loading, back) },
            { address, name, webSession -> download.value(address, name, webSession) },
            { error.value(it) },
        )
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (media == WebsiteMedia.QUARK_LOGIN) LaunchedEffect(session) {
        var delivered: String? = null
        while (true) {
            val cookie = session.quarkLoginCookie()
            if (cookie != null && cookie != delivered) {
                delivered = cookie
                login.value(cookie)
            }
            delay(1_200L)
        }
    }
    DisposableEffect(lifecycle, session) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> session.resume()
                Lifecycle.Event.ON_PAUSE -> session.pause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    key(session) {
        AndroidView(factory = session::create, modifier = modifier, onReset = null,
            onRelease = { session.close() }, update = { session.update(backRequest, reloadRequest, navigation) })
    }
}

private class AndroidGalWebsiteSession(
    private val initialUrl: String,
    initialBackRequest: Int,
    initialReloadRequest: Int,
    private val media: WebsiteMedia,
    private val allowPage: (String) -> Boolean,
    private val onPage: (String) -> Unit,
    private val onState: (Boolean, Boolean) -> Unit,
    private val onDownload: (String, String, GalWebsiteDownloadSession?) -> Unit,
    private val onError: (String) -> Unit,
) {
    private var container: FrameLayout? = null
    private var browser: WebView? = null
    private var downloadCapture: AndroidGalWebsiteDownloadCapture? = null
    private val quarkProfile = if (media == WebsiteMedia.QUARK_LOGIN) QuarkLoginProfilePrefix + randomUuid() else null
    private var quarkLoginCookies: CookieManager? = null
    private var loading = false
    private var topUrl = initialUrl
    private var consumedBack = initialBackRequest
    private var consumedReload = initialReloadRequest
    private var consumedNavigation: WebsiteNavigation? = null

    fun create(context: Context): FrameLayout = FrameLayout(context).also { frame ->
        container = frame
        createBrowser(frame)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createBrowser(frame: FrameLayout) {
        try {
            if (quarkProfile != null && !quarkWebLoginSupported()) {
                fail("此设备的 WebView 暂不支持夸克网页登录，请使用扫码登录。")
                return
            }
            val web = WebView(frame.context)
            browser = web
            val isolatedCookies = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                WebViewCompat.setProfile(web, when (media) {
                    WebsiteMedia.GAME -> GalWebsiteProfile
                    WebsiteMedia.ANIME -> "kayo-anime-drive"
                    WebsiteMedia.QUARK_LOGIN -> requireNotNull(quarkProfile)
                })
                WebViewCompat.getProfile(web).cookieManager
            } else null
            if (quarkProfile != null) quarkLoginCookies = isolatedCookies
            (isolatedCookies ?: CookieManager.getInstance()).setAcceptThirdPartyCookies(web, false)
            val capture = AndroidGalWebsiteDownloadCapture(isolatedCookies)
            downloadCapture = capture
            web.isSaveEnabled = false
            web.isSaveFromParentEnabled = false
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                safeBrowsingEnabled = true
                mediaPlaybackRequiresUserGesture = true
                setGeolocationEnabled(false)
            }
            web.webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) = request.deny()
                override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean = false
                override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                    callback.onReceiveValue(null)
                    return true
                }
            }
            web.webViewClient = websiteClient(capture)
            web.setDownloadListener { raw, userAgent, disposition, mime, _ ->
                if (!current(web)) return@setDownloadListener
                val address = galWebsiteUrl(raw.orEmpty())
                val name = address?.let { androidGalWebsiteFileName(it, disposition, mime, media) }
                updateState(false)
                if (address == null || name == null) onError("这个网页未提供可加入下载队列的 HTTPS 文件。")
                else onDownload(address, name, capture.take(address, userAgent))
            }
            frame.addView(web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            topUrl = initialUrl
            updateState(true)
            web.loadUrl(initialUrl)
        } catch (_: Exception) {
            browser?.let { releaseBrowser(it) }
            fail("无法启动内置网页，请检查 Android System WebView。")
        }
    }

    private fun websiteClient(capture: AndroidGalWebsiteDownloadCapture) = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!current(view)) return true
            val address = galWebsiteUrl(request.url.toString())
            capture.observe(request, address)
            if (address != null && (!request.isForMainFrame || allowPage(address))) return false
            if (request.isForMainFrame && request.hasGesture()) fail("Kayo 网页只支持公开 HTTPS 链接。")
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val address = galWebsiteUrl(request.url.toString())
            capture.observe(request, address)
            if (address != null) return null
            return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(byteArrayOf()))
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (!current(view)) return
            val address = galWebsiteUrl(url.orEmpty())
            if (address == null || !allowPage(address)) {
                capture.commit(null)
                view.stopLoading()
                fail("该网页跳转到不支持的地址。")
                return
            }
            topUrl = address
            updateState(true)
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            if (current(view) && isCurrentAddress(view, url)) capture.commit(galWebsiteUrl(url.orEmpty()))
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (current(view) && isCurrentAddress(view, url)) {
                updateState(false)
                galWebsiteUrl(url.orEmpty())?.takeIf(allowPage)?.let(onPage)
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            if (!current(view)) return
            galWebsiteUrl(url.orEmpty())?.takeIf(allowPage)?.let { address ->
                updateState(loading)
                if (!loading) onPage(address)
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (current(view) && request.isForMainFrame && isCurrentAddress(view, request.url.toString())) {
                capture.commit(null)
                fail("页面连接失败，请检查网络后重试。")
            }
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (!current(view) || !request.isForMainFrame || !isCurrentAddress(view, request.url.toString())) return
            val challenge = response.responseHeaders?.entries?.any { (key, value) ->
                key.equals("cf-mitigated", ignoreCase = true) && value.equals("challenge", ignoreCase = true)
            } == true
            if (!challenge) fail("站点暂时无法打开这个页面（HTTP ${response.statusCode}）。")
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (current(view) && isCurrentAddress(view, error.url)) {
                capture.commit(null)
                fail("无法验证该网站的 HTTPS 证书。")
            }
        }

        override fun onReceivedClientCertRequest(view: WebView, request: ClientCertRequest) = request.cancel()

        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) = handler.cancel()

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (current(view)) {
                releaseBrowser(view, rendererGone = true)
                fail("网页进程已中断，请刷新后重试。")
            }
            return true
        }
    }

    fun update(backRequest: Int, reloadRequest: Int, navigation: WebsiteNavigation?) {
        val next = navigation?.takeIf { it !== consumedNavigation }
        consumedNavigation = navigation
        val back = backRequest != consumedBack
        val reload = reloadRequest != consumedReload
        consumedBack = backRequest
        consumedReload = reloadRequest
        val web = browser
        when {
            next != null && web != null -> {
                val target = galWebsiteUrl(next.url)?.takeIf(allowPage) ?: return
                downloadCapture?.commit(null)
                web.loadUrl(target)
            }
            reload && web == null -> container?.let(::createBrowser)
            reload && web != null -> {
                downloadCapture?.commit(null)
                updateState(true)
                if (galWebsiteUrl(web.url.orEmpty()) != null) web.reload() else web.loadUrl(initialUrl)
            }
            back && web?.canGoBack() == true -> {
                downloadCapture?.commit(null)
                web.goBack()
            }
        }
    }

    fun resume() { browser?.onResume() }

    fun pause() { browser?.onPause() }

    fun close() {
        browser?.let { releaseBrowser(it) }
        container = null
    }

    fun quarkLoginCookie(): String? = quarkLoginCookies?.getCookie("$QuarkWebApi/file/sort")
        ?.takeIf { header -> header.split(';').any { it.trimStart().startsWith("__pus=") || it.trimStart().startsWith("__puus=") } }

    private fun current(web: WebView): Boolean = web === browser && container != null

    private fun isCurrentAddress(web: WebView, raw: String?): Boolean {
        val address = galWebsiteUrl(raw.orEmpty()) ?: return false
        return address == topUrl || address == galWebsiteUrl(web.url.orEmpty())
    }

    private fun updateState(isLoading: Boolean) {
        loading = isLoading
        onState(isLoading, browser?.canGoBack() == true)
    }

    private fun fail(message: String) {
        updateState(false)
        onError(message)
    }

    private fun releaseBrowser(web: WebView, rendererGone: Boolean = false) {
        browser = null
        downloadCapture = null
        container?.removeView(web)
        if (!rendererGone) {
            web.stopLoading()
            web.setDownloadListener(null)
        }
        web.destroy()
        quarkProfile?.let { profileName ->
            quarkLoginCookies?.removeAllCookies(null)
            quarkLoginCookies = null
            runCatching { ProfileStore.getInstance().deleteProfile(profileName) }
        }
    }
}

private class AndroidGalWebsiteDownloadCapture(private val isolatedCookies: CookieManager?) {
    private var committedPage: String? = null
    private var requestedGet: String? = null

    @Synchronized
    fun commit(page: String?) {
        committedPage = page
        requestedGet = null
    }

    // DownloadListener has no HTTP method. Observe the main-frame request before it becomes a download.
    @Synchronized
    fun observe(request: WebResourceRequest, address: String?) {
        if (committedPage == null || !request.isForMainFrame) return
        requestedGet = address?.substringBefore('#')?.takeIf { request.method == "GET" }
    }

    fun take(address: String, userAgent: String?): GalWebsiteDownloadSession? {
        val cookies = isolatedCookies ?: return null
        val page = takePageFor(address) ?: return null
        return GalWebsiteDownloadSession.capture(page, address, userAgent, cookies::getCookie)
    }

    @Synchronized
    private fun takePageFor(address: String): String? {
        val observed = requestedGet
        requestedGet = null
        return committedPage?.takeIf { observed == address.substringBefore('#') }
    }
}

private fun androidGalWebsiteFileName(address: String, disposition: String?, mime: String?, media: WebsiteMedia): String? {
    val fromPath = galWebsiteFileName(address, media)?.takeIf(::safeGalWebsiteLeaf)
    if (disposition.isNullOrBlank() && fromPath != null) return fromPath
    val guess = runCatching { URLUtil.guessFileName(address, disposition?.take(4_096), mime?.take(160)) }.getOrNull()
    val safeGuess = guess?.takeIf(::safeGalWebsiteLeaf)
    val candidate = safeGuess?.let { leaf ->
        val host = Uri.parse(address).host ?: return@let null
        val nameUrl = Uri.Builder().scheme("https").authority(host).appendPath(leaf).build().toString()
        galWebsiteFileName(nameUrl, media)
    }
    return candidate ?: fromPath
}

private fun safeGalWebsiteLeaf(name: String): Boolean =
    name.length in 1..160 && name.none { it.isISOControl() || it in "\\/:*?\"<>|" }
