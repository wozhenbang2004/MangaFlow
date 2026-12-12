package dev.mangaflow.anime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.MotionEvent
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.mangaflow.anime.cloud.DocumentOrigin
import dev.mangaflow.anime.cloud.isDocumentPage
import dev.mangaflow.anime.cloud.isDocumentShare
import kotlinx.coroutines.*
import org.json.JSONTokener
import kotlin.coroutines.resume

@Composable
internal actual fun DocumentReader(
    url: String, reload: Int, scan: Int, visible: Boolean, modifier: Modifier,
    onLink: (String) -> Unit, onSnapshot: (String) -> Unit, onStatus: (Boolean, String?) -> Unit,
    automatic: Boolean, onFinished: () -> Unit,
) {
    val link by rememberUpdatedState(onLink)
    val snapshot by rememberUpdatedState(onSnapshot)
    val status by rememberUpdatedState(onStatus)
    val finished by rememberUpdatedState(onFinished)
    key(url, reload, automatic) {
        AndroidView(
            factory = { context ->
                DocumentWebView(context, DocumentOrigin(url, automatic), scan, automatic,
                    { link(it) }, { snapshot(it) }, { busy, error -> status(busy, error) }, { finished() })
                    .also { if (isDocumentPage(url)) it.loadUrl(url) else it.fail("请检查金山文档分享地址") }
            },
            modifier = modifier,
            onReset = null,
            onRelease = { it.release() },
            update = {
                it.visibility = if (visible || automatic) android.view.View.VISIBLE else android.view.View.INVISIBLE
                if (visible) it.scanIfRequested(scan)
            },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
private class DocumentWebView(
    context: Context,
    private val origin: DocumentOrigin,
    private var lastScan: Int,
    private val automatic: Boolean,
    private val link: (String) -> Unit,
    private val snapshot: (String) -> Unit,
    private val status: (Boolean, String?) -> Unit,
    private val finished: () -> Unit,
) : WebView(context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var page = 0
    private var failed = false
    private var idle: Job? = null
    private var lastSnapshot: String? = null
    private var paging: Job? = null
    private var touched = -10_000L

    init {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            WebViewCompat.setProfile(this, "mangaflow-documents")
        }
        isSaveEnabled = false
        isSaveFromParentEnabled = false
        if (automatic) {
            isFocusable = false
            isClickable = false
            alpha = 0f
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptEnabled = true
            domStorageEnabled = true
            // Both target="_blank" and user-initiated window.open use the same navigation gate.
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val target = request.url.toString()
                if (origin.allows(target)) return false
                val gesture = request.hasGesture() || android.os.SystemClock.uptimeMillis() - touched in 0L..3000L
                touched = -10_000L
                if (scope.isActive && gesture) {
                    if (isDocumentShare(target)) link(target)
                    else status(false, if (isDocumentPage(target)) "请单独导入另一份文档" else "仅支持文档和网盘分享链接")
                }
                return true
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                // Main-frame form submissions do not go through shouldOverrideUrlLoading.
                if (!request.isForMainFrame || origin.allows(request.url.toString())) return null
                return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), null)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (!scope.isActive) return
                resetPage()
                failed = false
                if (origin.allows(url)) status(true, null)
                else {
                    view.stopLoading()
                    fail("请返回并检查金山文档分享地址")
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) fail("文档加载失败，请检查网络后刷新")
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, error: WebResourceResponse) {
                if (request.isForMainFrame) fail(when (error.statusCode) {
                    401, 403 -> "无法访问文档，请确认登录状态和分享权限"
                    404, 410 -> "文档不存在或分享已失效，请检查地址"
                    else -> "文档暂时无法打开，请稍后刷新"
                })
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (failed || !scope.isActive || url.substringBefore('#') != view.url?.substringBefore('#')) return
                status(false, null)
                if (!origin.loaded(url)) {
                    // A successful sign-in redirect starts a new page and cancels this wait.
                    if (automatic) idle = scope.launch {
                        delay(10_000)
                        if (!origin.loaded(view.url.orEmpty())) fail("内嵌资源需要登录或访问权限")
                    }
                    return
                }
                if (automatic) {
                    if (paging == null) paging = scope.launch { readPages() }
                    return
                }
                // WPS fills the outline and link rows asynchronously after the shell loads.
                scope.launch {
                    for (wait in listOf(1_000L, 2_000L, 4_000L)) {
                        delay(wait)
                        capture()
                    }
                }
            }
        }
        if (!automatic) setOnScrollChangeListener { _, _, _, _, _ -> afterScroll() }
    }

    // Nested document scroll containers may move without changing WebView.scrollY.
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (automatic) return false
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            touched = android.os.SystemClock.uptimeMillis()
            afterScroll()
        }
        return super.dispatchTouchEvent(event)
    }

    private fun afterScroll() {
        idle?.cancel()
        idle = scope.launch { delay(650); capture() }
    }

    fun scanIfRequested(scan: Int) {
        if (lastScan == scan) return
        lastScan = scan
        capture(manual = true)
    }

    private fun capture(manual: Boolean = false) {
        if (!scope.isActive || failed) return
        if (!origin.loaded(url.orEmpty())) {
            if (manual) status(false, "请先打开文档正文，再读取链接")
            return
        }
        val owner = page
        evaluateJavascript(documentSnapshotScript) { raw ->
            if (owner != page) return@evaluateJavascript
            scope.launch {
                val json = withContext(Dispatchers.Default) {
                    if (raw.isNullOrEmpty() || raw.first() != '"') null
                    else runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
                }
                if (owner != page || !origin.loaded(url.orEmpty())) return@launch
                if (json == null) {
                    if (manual) status(false, "无法读取正文，请滚动后重试或粘贴选区")
                } else if (manual || json != lastSnapshot) {
                    lastSnapshot = json
                    snapshot(json)
                }
            }
        }
    }

    private suspend fun readPages() {
        val owner = page
        delay(1_000)
        var atEnd = 0
        // The shared index owns the deadline. Do not truncate long virtualised catalogues.
        while (scope.isActive) {
            if (owner != page || !origin.loaded(url.orEmpty())) return
            val raw = evaluate(automaticDocumentSnapshotScript)
            val json = withContext(Dispatchers.Default) {
                if (raw?.firstOrNull() != '"') null
                else runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
            }
            if (owner != page) return
            if (json == null) {
                fail("暂时无法读取网盘资源，请重试")
                return
            }
            if (json != lastSnapshot) {
                lastSnapshot = json
                atEnd = 0
                snapshot(json)
            }
            val moved = when (evaluate(documentAdvanceScript)) {
                "true" -> true
                "false" -> false
                else -> { fail("网盘资源读取中断，请重试"); return }
            }
            atEnd = if (moved) 0 else atEnd + 1
            if (atEnd >= 8) {
                finished()
                return
            }
            delay(if (moved) 300 else 1_400)
        }
    }

    private suspend fun evaluate(script: String): String? = suspendCancellableCoroutine { continuation ->
        evaluateJavascript(script) { value -> if (continuation.isActive) continuation.resume(value) }
    }

    private fun resetPage() {
        page++
        lastSnapshot = null
        paging = null
        scope.coroutineContext.cancelChildren()
    }

    fun fail(message: String) {
        if (!scope.isActive) return
        resetPage()
        failed = true
        status(false, message)
        if (automatic) finished()
    }

    fun release() {
        scope.cancel()
        webViewClient = WebViewClient()
        stopLoading()
        destroy()
    }
}
