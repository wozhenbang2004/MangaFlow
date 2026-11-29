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
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream

private const val GalWebsiteProfile = "kayo-galgame-web"

@Composable
internal actual fun GalWebsiteContent(
    url: String,
    modifier: Modifier,
    backRequest: Int,
    reloadRequest: Int,
    onState: (loading: Boolean, canGoBack: Boolean) -> Unit,
    onDownload: (url: String, fileName: String) -> Unit,
    onError: (String) -> Unit,
) {
    val state = rememberUpdatedState(onState)
    val download = rememberUpdatedState(onDownload)
    val error = rememberUpdatedState(onError)
    val initialUrl = remember(url) { galWebsiteUrl(url) }
    if (initialUrl == null) {
        Box(modifier)
        LaunchedEffect(url) {
            state.value(false, false)
            error.value("网页地址无效，请使用公开 HTTPS 链接。")
        }
        return
    }

    val session = remember(initialUrl) {
        AndroidGalWebsiteSession(initialUrl, backRequest, reloadRequest,
            { loading, back -> state.value(loading, back) }, { address, name -> download.value(address, name) },
            { error.value(it) })
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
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
            onRelease = { session.close() }, update = { session.update(backRequest, reloadRequest) })
    }
}

private class AndroidGalWebsiteSession(
    private val initialUrl: String,
    initialBackRequest: Int,
    initialReloadRequest: Int,
    private val onState: (Boolean, Boolean) -> Unit,
    private val onDownload: (String, String) -> Unit,
    private val onError: (String) -> Unit,
) {
    private var container: FrameLayout? = null
    private var browser: WebView? = null
    private var loading = false
    private var topUrl = initialUrl
    private var consumedBack = initialBackRequest
    private var consumedReload = initialReloadRequest

    fun create(context: Context): FrameLayout = FrameLayout(context).also { frame ->
        container = frame
        createBrowser(frame)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createBrowser(frame: FrameLayout) {
        try {
            val web = WebView(frame.context)
            browser = web
            val cookieManager = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                WebViewCompat.setProfile(web, GalWebsiteProfile)
                WebViewCompat.getProfile(web).cookieManager
            } else CookieManager.getInstance()
            cookieManager.setAcceptThirdPartyCookies(web, false)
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
            web.webViewClient = websiteClient()
            web.setDownloadListener { raw, _, disposition, mime, _ ->
                if (!current(web)) return@setDownloadListener
                val address = galWebsiteUrl(raw.orEmpty())
                val name = address?.let { androidGalWebsiteFileName(it, disposition, mime) }
                updateState(false)
                if (address == null || name == null) onError("这个网页未提供可加入下载队列的 HTTPS 文件。")
                else onDownload(address, name)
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

    private fun websiteClient() = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!current(view)) return true
            if (galWebsiteUrl(request.url.toString()) != null) return false
            if (request.isForMainFrame && request.hasGesture()) fail("Kayo 网页只支持公开 HTTPS 链接。")
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (galWebsiteUrl(request.url.toString()) != null) return null
            return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(byteArrayOf()))
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (!current(view)) return
            val address = galWebsiteUrl(url.orEmpty())
            if (address == null) {
                view.stopLoading()
                fail("该网页跳转到不支持的地址。")
                return
            }
            topUrl = address
            updateState(true)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (current(view) && isCurrentAddress(view, url)) updateState(false)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            if (current(view) && galWebsiteUrl(url.orEmpty()) != null) updateState(loading)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (current(view) && request.isForMainFrame && isCurrentAddress(view, request.url.toString())) {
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
            if (current(view) && isCurrentAddress(view, error.url)) fail("无法验证该网站的 HTTPS 证书。")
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

    fun update(backRequest: Int, reloadRequest: Int) {
        val back = backRequest != consumedBack
        val reload = reloadRequest != consumedReload
        consumedBack = backRequest
        consumedReload = reloadRequest
        val web = browser
        when {
            reload && web == null -> container?.let(::createBrowser)
            reload && web != null -> {
                updateState(true)
                if (galWebsiteUrl(web.url.orEmpty()) != null) web.reload() else web.loadUrl(initialUrl)
            }
            back && web?.canGoBack() == true -> web.goBack()
        }
    }

    fun resume() { browser?.onResume() }

    fun pause() { browser?.onPause() }

    fun close() {
        browser?.let { releaseBrowser(it) }
        container = null
    }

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
        container?.removeView(web)
        if (!rendererGone) {
            web.stopLoading()
            web.setDownloadListener(null)
        }
        web.destroy()
    }
}

private fun androidGalWebsiteFileName(address: String, disposition: String?, mime: String?): String? {
    val fromPath = galWebsiteFileName(address)?.takeIf(::safeGalWebsiteLeaf)
    if (disposition.isNullOrBlank() && fromPath != null) return fromPath
    val guess = runCatching { URLUtil.guessFileName(address, disposition?.take(4_096), mime?.take(160)) }.getOrNull()
    val safeGuess = guess?.takeIf(::safeGalWebsiteLeaf)
    val candidate = safeGuess?.let { leaf ->
        val host = Uri.parse(address).host ?: return@let null
        val nameUrl = Uri.Builder().scheme("https").authority(host).appendPath(leaf).build().toString()
        galWebsiteFileName(nameUrl)
    }
    return candidate ?: fromPath
}

private fun safeGalWebsiteLeaf(name: String): Boolean =
    name.length in 1..160 && name.none { it.isISOControl() || it in "\\/:*?\"<>|" }
