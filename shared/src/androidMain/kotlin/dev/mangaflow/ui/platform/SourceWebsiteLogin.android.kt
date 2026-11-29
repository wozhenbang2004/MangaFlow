package dev.mangaflow.ui.platform

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.mangaflow.novel.NovelWebsiteAccounts
import java.util.UUID

internal actual fun sourceWebsiteLoginSupported(): Boolean = false

internal actual fun wenkuWebsiteLoginSupported(): Boolean =
    runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }.getOrDefault(false)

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
) {
    if (website != ReviewedSourceWebsite.WENKU8) return
    val ready = rememberUpdatedState(onReady)
    val loading = rememberUpdatedState(onLoading)
    val credential = rememberUpdatedState(onCredential)
    val error = rememberUpdatedState(onError)
    val session = remember(website, initialUrl) {
        AndroidWenkuWebsiteSession(website, initialUrl, { ready.value(it) },
            { loading.value(it) }, { credential.value(it) }, { error.value(it) })
    }
    DisposableEffect(session) { onDispose { session.close() } }
    AndroidView(factory = session::create, modifier = modifier, onReset = null, onRelease = { session.close() })
    LaunchedEffect(session, connectRequest) { if (connectRequest > 0) session.connect() }
}

/** One ephemeral browser profile for the user's own first-party website session. */
private class AndroidWenkuWebsiteSession(
    private val website: ReviewedSourceWebsite,
    private val initialUrl: String,
    private val onReady: (Boolean) -> Unit,
    private val onLoading: (Boolean) -> Unit,
    private val onCredential: (List<String>) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val profileName = PROFILE_PREFIX + UUID.randomUUID()
    private var view: WebView? = null
    private var profile: Profile? = null
    private var pendingCookies: CookieManager? = null
    private var completed = false
    private var closed = false
    private var released = false
    private var cleanRelease = true
    private val loadTimeout = Runnable { fail("文库官网登录页连接超时，请重新打开。") }
    private val sessionTimeout = Runnable { fail("本次登录已过期，请重新打开官网。") }
    private val cleanupTimeout = Runnable {
        if (pendingCookies != null) fail("临时登录数据清理超时，账号尚未保存。")
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun create(context: Context): FrameLayout = FrameLayout(context).also { container ->
        if (closed) return@also
        if (!website.allows(initialUrl) || !wenkuWebsiteLoginSupported()) {
            fail("请更新 Android System WebView 或 Chrome，或者在系统浏览器中打开原站。")
            return@also
        }
        try {
            val profiles = ProfileStore.getInstance()
            profiles.allProfileNames.filter { it.startsWith(PROFILE_PREFIX) && it !in liveProfiles }
                .forEach { name -> runCatching { profiles.deleteProfile(name) } }
            val browser = WebView(context)
            view = browser
            WebViewCompat.setProfile(browser, profileName)
            liveProfiles.add(profileName)
            val browserProfile = WebViewCompat.getProfile(browser)
            profile = browserProfile
            browserProfile.cookieManager.setAcceptCookie(true)
            browserProfile.cookieManager.setAcceptThirdPartyCookies(browser, false)
            browser.isSaveEnabled = false
            browser.isSaveFromParentEnabled = false
            browser.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
            browser.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean = true
            }
            browser.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(webView: WebView, request: WebResourceRequest): Boolean =
                    closed || released || if (request.isForMainFrame) !website.allows(request.url.toString())
                    else request.url.scheme != "https"

                override fun onPageStarted(webView: WebView, url: String?, favicon: Bitmap?) {
                    if (!current(webView)) return
                    if (!website.allows(url.orEmpty())) {
                        fail("文库登录页已离开原站，请重新打开。")
                        return
                    }
                    completed = false
                    onReady(false)
                    onLoading(true)
                    handler.removeCallbacks(loadTimeout)
                    handler.postDelayed(loadTimeout, 45_000L)
                }

                override fun onPageFinished(webView: WebView, url: String?) {
                    if (!current(webView) || url != webView.url || !website.allows(url.orEmpty())) return
                    handler.removeCallbacks(loadTimeout)
                    completed = true
                    onLoading(false)
                    onReady(credentials() != null)
                }

                override fun onReceivedError(webView: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (current(webView) && request.isForMainFrame) fail("文库官网登录页连接失败，请检查网络后重试。")
                }

                override fun onReceivedHttpError(webView: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (!current(webView) || !request.isForMainFrame) return
                    val challenge = response.responseHeaders?.entries?.any { (key, value) ->
                        key.equals("cf-mitigated", ignoreCase = true) && value.equals("challenge", ignoreCase = true)
                    } == true
                    // Let the original site render any verification it explicitly requests from the user.
                    if (!challenge) fail("文库官网登录页暂不可用（HTTP ${response.statusCode}）。")
                }

                override fun onReceivedSslError(webView: WebView, sslHandler: SslErrorHandler, error: SslError) {
                    sslHandler.cancel()
                    if (current(webView)) fail("无法验证文库官网的安全连接。")
                }

                override fun onRenderProcessGone(webView: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (current(webView)) fail("文库登录页已关闭，请重新打开。")
                    return true
                }
            }
            container.addView(browser, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            handler.postDelayed(sessionTimeout, 15 * 60_000L)
            handler.postDelayed(loadTimeout, 45_000L)
            onLoading(true)
            browser.loadUrl(initialUrl)
        } catch (_: Exception) {
            fail("无法建立独立的文库官网登录环境。")
        }
    }

    private fun current(browser: WebView): Boolean = !closed && !released && browser === view

    private fun credentials(): List<String>? {
        if (closed || released || !completed || website.allows(view?.url.orEmpty()).not()) return null
        val cookies = profile?.cookieManager?.getCookie(NovelWebsiteAccounts.WENKU_ORIGIN).orEmpty()
        fun read(name: String): String? = cookies.split(';').mapNotNull { field ->
            val pair = field.trim()
            pair.substringAfter('=', "").takeIf { pair.substringBefore('=') == name && NovelWebsiteAccounts.acceptedCookie(it) }
        }.distinct().singleOrNull()
        val userInfo = read("jieqiUserInfo") ?: return null
        return listOf(userInfo, read("PHPSESSID").orEmpty())
    }

    fun connect() {
        val receipt = credentials() ?: return
        val cookies = profile?.cookieManager ?: return fail("临时登录环境无法关闭，账号尚未保存。")
        onReady(false)
        onLoading(true)
        pendingCookies = cookies
        if (!release(clearCookies = false)) {
            fail("临时登录页面未完全关闭，账号尚未保存。")
            return
        }
        handler.postDelayed(cleanupTimeout, 15_000L)
        try {
            cookies.removeAllCookies {
                if (closed || pendingCookies !== cookies) return@removeAllCookies
                handler.removeCallbacks(cleanupTimeout)
                handler.removeCallbacks(sessionTimeout)
                pendingCookies = null
                onLoading(false)
                onCredential(receipt)
            }
        } catch (_: Exception) {
            fail("临时登录数据清理失败，账号尚未保存。")
        }
    }

    fun close() {
        if (closed) return
        closed = true
        handler.removeCallbacks(loadTimeout)
        handler.removeCallbacks(sessionTimeout)
        handler.removeCallbacks(cleanupTimeout)
        release(clearCookies = true)
        clean { pendingCookies?.removeAllCookies(null) }
        pendingCookies = null
    }

    private fun release(clearCookies: Boolean): Boolean {
        if (released) return cleanRelease
        released = true
        val browser = view
        view = null
        clean { browser?.stopLoading() }
        clean { profile?.webStorage?.deleteAllData() }
        val cookies = profile?.cookieManager
        profile = null
        clean { browser?.clearHistory() }
        clean { browser?.clearCache(true) }
        clean { (browser?.parent as? ViewGroup)?.removeView(browser) }
        clean { browser?.destroy() }
        if (clearCookies) clean { cookies?.removeAllCookies(null) }
        liveProfiles.remove(profileName)
        return cleanRelease
    }

    private inline fun clean(action: () -> Unit) {
        try { action() } catch (_: Exception) { cleanRelease = false }
    }

    private fun fail(message: String) {
        if (closed) return
        close()
        onReady(false)
        onLoading(false)
        onError(message + if (cleanRelease) "" else "\n临时登录数据清理未完成。")
    }

    companion object {
        private const val PROFILE_PREFIX = "mangaflow_wenku_login_"
        private val liveProfiles = mutableSetOf<String>() // WebView callbacks run on the main thread.
    }
}
