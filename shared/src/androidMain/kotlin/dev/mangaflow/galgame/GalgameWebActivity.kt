package dev.mangaflow.galgame

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.mangaflow.platform.sha256
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.AndroidLandscapeSystemBars
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream

private val kirikiriSdl2License = """
    Copyright (C) Kirikiri SDL2 Developers

    Permission is hereby granted, free of charge, to any person obtaining a copy
    of this software and associated documentation files (the "Software"), to deal
    in the Software without restriction, including without limitation the rights
    to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
    copies of the Software, and to permit persons to whom the Software is
    furnished to do so, subject to the following conditions:

    The above copyright notice and this permission notice shall be included in
    all copies or substantial portions of the Software.

    THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
    IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
    FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL
    THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
    LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
    OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
    THE SOFTWARE.
""".trimIndent()

class GalgameWebActivity : ComponentActivity() {
    private var gameView: WebView? = null
    private var closing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val tree = intent.getStringExtra(GAL_WEB_TREE)
        val title = intent.getStringExtra(GAL_WEB_NAME)?.take(160) ?: "吉里吉里"
        val libraryId = intent.getStringExtra(GAL_WEB_GAME).orEmpty()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = closePlayer()
        })
        setContent {
            AndroidLandscapeSystemBars()
            MaterialTheme(colorScheme = darkColorScheme()) {
                if (tree == null) CoreSetup()
                else GamePlayer(tree, title, libraryId)
            }
        }
    }

    @Composable
    private fun CoreSetup() {
        val scope = rememberCoroutineScope()
        var prepared by remember { mutableStateOf(false) }
        var checking by remember { mutableStateOf(true) }
        var loading by remember { mutableStateOf(false) }
        var progress by remember { mutableStateOf<Float?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        var showLicense by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            prepared = galWebCoreVerified(applicationContext)
            checking = false
        }
        Box(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding().padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(GAL_WEB_TITLE, style = MaterialTheme.typography.headlineMedium)
                Text(
                    "在漫流内运行兼容的单个 data.xp3（最多 ${GAL_WEB_MAX_MIB} MB）。" +
                        "核心需单独下载，游戏文件仍留在你授权的文件夹。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    if (checking) "正在核对已下载的核心"
                    else if (prepared) "核心已校验，可以返回游戏库开始"
                    else "Kirikiri SDL2 · WebAssembly · MIT",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (checking || loading) {
                    val current = progress
                    if (current == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress = { current }, modifier = Modifier.fillMaxWidth())
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!prepared) MotionButton(enabled = !checking && !loading, onClick = {
                        error = null
                        loading = true
                        scope.launch {
                            try {
                                installGalWebCore(applicationContext) { received ->
                                    withContext(Dispatchers.Main.immediate) { progress = received }
                                }
                                prepared = true
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                error = failure.message?.take(100) ?: "下载或校验失败，请重试。"
                            } finally {
                                loading = false
                            }
                        }
                    }) { Text(if (error == null) "下载核心" else "重新下载") }
                    MotionTextButton(onClick = ::finish) { Text(if (loading) "取消" else "返回游戏库") }
                }
                MotionTextButton(onClick = { showLicense = true }) { Text("查看引擎来源与许可证") }
            }
        }
        if (showLicense) {
            GalPanel("吉里吉里 SDL2 · MIT", onDismiss = { showLicense = false }) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("https://github.com/krkrsdl2/krkrsdl2", style = MaterialTheme.typography.bodyMedium)
                        Text(kirikiriSdl2License, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    @Composable
    private fun GamePlayer(tree: String, title: String, libraryId: String) {
        var data by remember { mutableStateOf<GalWebGameData?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(tree) {
            try {
                check(galWebCoreVerified(applicationContext)) { "内置核心需要重新准备。" }
                data = checkGalWebGameData(applicationContext, tree)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message?.take(110) ?: "无法读取已授权的游戏文件。"
            }
        }
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium)
                MotionTextButton(onClick = ::closePlayer) { Text("退出游戏") }
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                val archive = data
                val failure = error
                when {
                    failure != null -> Text(failure, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error)
                    archive == null -> CircularProgressIndicator()
                    else -> AndroidView(
                        factory = {
                            buildGameView(archive, stableWebHost(tree, libraryId)) { error = it }
                                .also { gameView = it }
                        },
                        modifier = Modifier.fillMaxSize(),
                        onReset = null,
                        onRelease = { web ->
                            if (gameView === web) gameView = null
                            web.stopLoading()
                            web.destroy()
                        },
                    )
                }
            }
        }
    }

    private fun buildGameView(data: GalWebGameData, host: String, fail: (String) -> Unit): WebView {
        val core = galWebCoreDir(applicationContext)
        val webview = WebView(this)
        webview.setBackgroundColor(android.graphics.Color.BLACK)
        webview.isFocusableInTouchMode = true
        webview.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_NO_CACHE
            mediaPlaybackRequiresUserGesture = false
            setGeolocationEnabled(false)
        }
        webview.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: android.webkit.PermissionRequest) = request.deny()
        }
        webview.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val url = request.url
                if (request.method != "GET" || !galWebOrigin(url, host)) return blockedGalWebRequest()
                val path = url.encodedPath?.removePrefix("/") ?: return blockedGalWebRequest()
                try {
                    if (path == "data.xp3") {
                        val input = contentResolver.openInputStream(data.uri) ?: return blockedGalWebRequest()
                        return respondGalWeb("application/octet-stream", FixedSizeInput(input, data.length), data.length)
                    }
                    val asset = galWebAssets[path] ?: return blockedGalWebRequest()
                    val file = File(core, path)
                    if (path == "index.html") {
                        val html = file.readText().replace("</head>", "$GAL_WEB_STYLE</head>")
                        val bytes = html.encodeToByteArray()
                        return respondGalWeb(asset.mime, ByteArrayInputStream(bytes), bytes.size.toLong())
                    }
                    return respondGalWeb(asset.mime, file.inputStream().buffered(), asset.bytes)
                } catch (_: Exception) {
                    return blockedGalWebRequest()
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) fail("内置播放器加载失败，请重新打开游戏。")
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (galWebOrigin(request.url, host) && request.url.encodedPath?.removePrefix("/") in galWebRoutes) {
                    fail("内置播放器无法读取游戏包或核心文件。")
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (gameView === view) gameView = null
                fail("内置播放器已中断，请关掉其他应用后重试，或改用其他运行方式。")
                return true
            }
        }
        webview.loadUrl("https://$host/index.html")
        return webview
    }

    override fun onResume() {
        super.onResume()
        gameView?.onResume()
    }

    override fun onPause() {
        gameView?.let { web ->
            if (!closing) web.evaluateJavascript(GAL_WEB_FLUSH, null)
            web.onPause()
        }
        super.onPause()
    }

    private fun closePlayer() {
        val view = gameView
        if (view == null) {
            finish()
            return
        }
        if (closing) return
        closing = true
        val startedAt = SystemClock.elapsedRealtime()
        fun checkSave() {
            if (isFinishing || isDestroyed) return
            view.evaluateJavascript("window.__kayoGalSavePending === true") { pending ->
                if (pending == "true" && SystemClock.elapsedRealtime() - startedAt < 2_000L) {
                    view.postDelayed({ checkSave() }, 100L)
                } else finish()
            }
        }
        view.evaluateJavascript(GAL_WEB_FLUSH) { checkSave() }
        view.postDelayed({ if (!isFinishing && !isDestroyed) finish() }, 2_100L)
    }
}

private fun stableWebHost(tree: String, libraryId: String): String {
    val hash = sha256("$tree\u0000$libraryId".encodeToByteArray()).take(16)
        .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    return "g-$hash.kayo-galgame.invalid"
}

private val galWebRoutes = galWebAssets.keys + "data.xp3"

private fun galWebOrigin(url: Uri, host: String): Boolean = url.scheme == "https" &&
    url.host == host && url.port == -1 && url.encodedUserInfo == null && url.encodedQuery == null

private fun respondGalWeb(mime: String, stream: InputStream, length: Long): WebResourceResponse =
    WebResourceResponse(mime, if (mime == "text/html" || mime == "application/javascript") "UTF-8" else null,
        200, "OK", mapOf(
            "Content-Length" to length.toString(),
            "Cache-Control" to "no-store",
            "X-Content-Type-Options" to "nosniff",
            "X-DNS-Prefetch-Control" to "off",
            "Content-Security-Policy" to GAL_WEB_CSP,
        ), stream)

private fun blockedGalWebRequest(): WebResourceResponse = WebResourceResponse(
    "text/plain", "UTF-8", 404, "Not Found", mapOf("Cache-Control" to "no-store"),
    ByteArrayInputStream(ByteArray(0)),
)

private class FixedSizeInput(input: InputStream, private var remaining: Long) : FilterInputStream(input) {
    override fun read(): Int {
        if (remaining == 0L) return -1
        val value = super.read()
        if (value >= 0) remaining--
        return value
    }

    override fun skip(count: Long): Long {
        if (count <= 0 || remaining == 0L) return 0L
        val skipped = super.skip(minOf(count, remaining))
        remaining -= skipped
        return skipped
    }

    override fun available(): Int = minOf(super.available().toLong(), remaining).toInt()

    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return -1
        val received = super.read(bytes, offset, minOf(length.toLong(), remaining).toInt())
        if (received > 0) remaining -= received
        return received
    }
}

// Only the verified upstream page and engine execute JS. Its Emscripten build
// uses both inline startup scripts and eval for WASM binding; destinations stay fixed.
private const val GAL_WEB_CSP =
    "default-src 'none'; script-src 'self' 'unsafe-inline' 'unsafe-eval'; style-src 'unsafe-inline'; " +
        "img-src 'self' data: blob:; connect-src 'self'; media-src 'self' blob: data:; " +
        "font-src 'self' data:; worker-src 'none'; object-src 'none'; frame-src 'none'; " +
        "base-uri 'none'; form-action 'none'; frame-ancestors 'none'"

private const val GAL_WEB_STYLE = """
<script>
for (const name of ["RTCPeerConnection", "webkitRTCPeerConnection", "WebTransport"]) {
  Object.defineProperty(window, name, { value: undefined, configurable: false, writable: false });
}
</script>
<style>
body { margin: 0 !important; background: #080b10; color: #dde4ee; }
body > a { display: none !important; }
#statusbar_container { min-height: 36px; text-align: center; }
.emscripten_border { border: 0 !important; display: grid; place-items: center; }
canvas.emscripten { max-width: 100vw; max-height: calc(100vh - 40px); object-fit: contain; }
</style>
"""

private const val GAL_WEB_FLUSH = """
(function() {
  if (!window.Module || !Module.FS || window.__kayoGalSavePending) return;
  window.__kayoGalSavePending = true;
  try {
    Module.FS.syncfs(false, function() { window.__kayoGalSavePending = false; });
  } catch (_) { window.__kayoGalSavePending = false; }
})()
"""
