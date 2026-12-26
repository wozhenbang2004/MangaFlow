package dev.mangaflow.galgame

import android.app.AlertDialog
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

/** Executes the publisher's packaged browser game. There is no file URL, native JS interface or remote fallback. */
class GalLocalHtmlActivity : ComponentActivity() {
    private lateinit var frame: FrameLayout
    private var gameView: WebView? = null
    private var session: GalHostSession? = null
    private var menu: AlertDialog? = null
    private var foreground = false
    private var storage: GalHtmlStorage? = null
    private var assets: GalHtmlAssets? = null
    private var preparation: Job? = null
    private var accessWatch: Job? = null
    private var backup: Job? = null
    private var failed = false
    private var leaving = false
    private var paused = false
    private var gameFrame = false
    private var receiptClosed = false
    private var watching = false
    private var startupNotice: AlertDialog? = null
    private var engine = GalEngine.UNKNOWN

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        frame = FrameLayout(this)
        frame.setBackgroundColor(Color.BLACK)
        frame.addView(ProgressBar(this), FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
        frame.addView(android.widget.TextView(this).apply {
            text = "正在读取并准备本地游戏快照…"
            setTextColor(Color.WHITE)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply { topMargin = dp(56) })
        setContentView(frame)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = openMenu()
        })
        val folder = intent.getStringExtra("folder") ?: return finish()
        val game = intent.getStringExtra("game") ?: return finish()
        engine = GalEngine.entries.firstOrNull { it.name == intent.getStringExtra("engine") } ?: return finish()
        val requested = intent.getStringExtra("entry") ?: return finish()
        val expectedScripts = intent.getStringExtra("identity") ?: return finish()
        preparation = lifecycleScope.launch {
            try {
                val (layout, files) = withContext(Dispatchers.IO) {
                    val source = androidGalGameFiles(applicationContext, folder)
                    val layout = findGalHtmlLayouts(source).singleOrNull()
                    check(layout != null && !layout.ambiguous && layout.entry == requested) {
                        "游戏目录的发行版或入口已变化，请返回作品详情重新识别。"
                    }
                    layout to source
                }
                val copy = prepareGalHtmlAssets(applicationContext, files, layout, expectedScripts)
                assets = copy
                watchAccess(copy)
                val saveStore = openGalHtmlStorage(applicationContext, game, copy.identity)
                storage = saveStore
                val resources = GalHtmlResources(copy, saveStore.host) { failure ->
                    runOnUiThread { revokeAccess(copy, failure) }
                }
                val device = withContext(Dispatchers.IO) { galEvidenceDevice(applicationContext) }
                buildView(saveStore.host, layout.entry.substringAfterLast('/'), resources) {
                    session = device.session(applicationContext, game, copy.identity, galWebViewCore("本地网页 · " + engine.title),
                        folder, GalRunner.LOCAL_HTML, htmlEvidenceEntry(requested, expectedScripts))
                    updateTiming()
                }
                if (!foreground || menu != null) pauseGame()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (problem: Exception) {
                showFailure(problem.message?.take(160) ?: "无法读取这个网页发行版。")
            }
        }
    }

    private fun watchAccess(copy: GalHtmlAssets, resumeAfterCheck: Boolean = false) {
        accessWatch?.cancel()
        accessWatch = lifecycleScope.launch {
            var resume = resumeAfterCheck
            while (assets === copy && !isFinishing) {
                try { withContext(Dispatchers.IO) { copy.checkAccess() } }
                catch (lost: GalHtmlAccessLost) { revokeAccess(copy, lost); return@launch }
                if (resume && foreground && assets === copy) resumeGame()
                resume = false
                delay(if (foreground) 4_000L else 12_000L)
            }
        }
    }

    private fun revokeAccess(copy: GalHtmlAssets, failure: GalHtmlAccessLost) {
        if (assets !== copy || isFinishing || isDestroyed) return
        preparation?.cancel()
        closeReceipt("游戏目录授权已失效，未取得本次退出备份回执")
        showFailure(failure.message ?: "无法继续读取已授权的游戏目录。")
    }

    @Suppress("SetJavaScriptEnabled")
    private fun buildView(host: String, entry: String, resources: GalHtmlResources, onCreated: () -> Unit) {
        val web = WebView(this)
        gameView = web
        onCreated()
        web.setBackgroundColor(Color.BLACK)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        check(WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            "系统 WebView 版本过低，请更新后重试本地网页游戏。"
        }
        WebViewCompat.addDocumentStartJavaScript(web, GalHtmlPageControls, setOf("https://$host"))
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.scheme != "https" || request.url.host != host || request.url.userInfo != null || request.url.port != -1
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                resources.serve(request)
            override fun onPageFinished(view: WebView, url: String) {
                if (!gameFrame && !watching && Uri.parse(url).host == host) observeGameFrame(view)
            }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (gameView === view && request.isForMainFrame) showFailure("游戏入口暂时不可读取，请检查目录授权。")
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (gameView === view) {
                    gameView = null
                    frame.removeView(view)
                    view.destroy()
                    showFailure("游戏画面已停止。可返回原作品重新启动。")
                }
                return true
            }
        }
        frame.removeAllViews()
        frame.addView(web, FrameLayout.LayoutParams(-1, -1))
        val button = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_more)
            contentDescription = "游戏菜单"
            setColorFilter(Color.WHITE)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0x66000000)
                cornerRadius = dp(24).toFloat()
            }
            setOnClickListener { openMenu() }
        }
        frame.addView(button, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(8); marginEnd = dp(12)
        })
        web.requestFocus()
        web.loadUrl(Uri.Builder().scheme("https").authority(host).appendPath(entry).build().toString())
    }

    private fun observeGameFrame(web: WebView) {
        watching = true
        val checkFrame = if (engine == GalEngine.TYRANO)
            "!!(window.TYRANO && TYRANO.kag && TYRANO.kag.ftag && TYRANO.kag.ftag.current_order_index >= 0 && document.querySelector('#tyrano_base')?.getBoundingClientRect().width > 0)"
        else "!!(window.SceneManager && SceneManager._scene && (typeof SceneManager._scene.isStarted === 'function' ? SceneManager._scene.isStarted() : SceneManager._sceneStarted) && window.Graphics && Graphics.frameCount > 0 && ((window.Scene_Title && SceneManager._scene instanceof Scene_Title) || (window.Scene_Map && SceneManager._scene instanceof Scene_Map)))"
        lifecycleScope.launch {
            var foregroundChecks = 0
            while (!gameFrame && gameView === web && !isFinishing) {
                if (foreground && hasWindowFocus() && menu == null) web.evaluateJavascript(checkFrame) { value ->
                    if (value == "true" && !gameFrame && foreground && gameView === web) {
                        web.postVisualStateCallback(1, object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                if (!gameFrame && gameView === web && foreground && hasWindowFocus() && menu == null && !leaving) {
                                    gameFrame = true
                                    session?.firstFrame()
                                }
                            }
                        })
                    }
                }
                if (foreground && menu == null && !leaving && startupNotice == null && ++foregroundChecks >= 80) {
                    foregroundChecks = 0
                    startupNotice = AlertDialog.Builder(this@GalLocalHtmlActivity)
                        .setMessage("仍未收到游戏标题或场景画面。可以继续等待，或返回作品检查发行版。")
                        .setPositiveButton("继续等待", null)
                        .setNegativeButton("返回作品") { _, _ -> finishWithSnapshot() }
                        .setOnDismissListener { startupNotice = null }.show()
                }
                delay(750)
            }
            watching = false
            while (gameFrame && gameView === web && !isFinishing) {
                delay(30_000L)
                if (gameView === web && foreground && menu == null && !leaving) session?.checkpoint()
            }
        }
    }

    private fun pauseGame() {
        if (paused || gameView == null) return
        paused = true
        session?.setForeground(false)
        gameView?.apply {
            evaluateJavascript("""(function(){window.__kayoLocalClock?.pause();window.__kayoPlaying=Array.from(document.querySelectorAll('audio,video')).filter(e=>!e.paused);window.__kayoPlaying.forEach(e=>e.pause());var c=window.Howler?.ctx||window.WebAudio?._context;if(c?.state==='running'){window.__kayoAudio=c;c.suspend()}})()""", null)
            onPause()
        }
    }

    private fun resumeGame() {
        if (!foreground || menu != null || leaving) return
        paused = false
        gameView?.apply {
            onResume()
            evaluateJavascript("""(function(){window.__kayoLocalClock?.resume();(window.__kayoPlaying||[]).forEach(e=>e.play().catch(()=>{}));window.__kayoPlaying=[];window.__kayoAudio?.resume();window.__kayoAudio=null})()""", null)
        }
        updateTiming()
    }

    private fun updateTiming() {
        session?.setForeground(foreground && hasWindowFocus() && menu == null && !paused && !leaving && !failed)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        updateTiming()
    }

    override fun onPause() {
        foreground = false
        if (menu == null) pauseGame()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        assets?.let { watchAccess(it, resumeAfterCheck = true) } ?: resumeGame()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_BUTTON_START || keyCode == KeyEvent.KEYCODE_MENU) && event.repeatCount == 0) {
            openMenu()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun openMenu() {
        if (isFinishing || menu != null || leaving) return
        val web = gameView
        pauseGame()
        val gameMenu = if (engine == GalEngine.TYRANO)
            "var m=window.TYRANO?.kag?.menu;if(m&&typeof m.showMenu==='function'){m.showMenu();return true}"
        else "var m=window.SceneManager;if(m&&window.Scene_Map&&m._scene instanceof Scene_Map&&window.Scene_Menu&&window.\$gameSystem?.isMenuEnabled()){m.push(window.Scene_Menu);return true}"
        val choices = mutableListOf("继续游戏")
        if (gameFrame && web != null) choices.add("打开游戏自带菜单")
        choices.add("退出并返回作品")
        // The platform alert title is line-limited. Put session status ahead of long edition names.
        val heading = listOfNotNull(session?.timeLabel(), intent.getStringExtra("title") ?: "游戏菜单").joinToString("\n")
        menu = AlertDialog.Builder(this).setTitle(heading)
            .setItems(choices.toTypedArray()) { _, choice ->
                when (choices[choice]) {
                    "打开游戏自带菜单" -> web?.post { web.evaluateJavascript("(function(){$gameMenu;return false})()") {
                        if (it != "true") android.widget.Toast.makeText(this, "当前场景未开放游戏菜单。", android.widget.Toast.LENGTH_SHORT).show()
                    } }
                    "退出并返回作品" -> finishWithSnapshot()
                }
            }.setOnDismissListener { menu = null; if (!isFinishing) resumeGame() }.create()
        menu?.show()
    }

    private fun finishWithSnapshot() {
        if (leaving) return
        val lease = storage
        if (lease == null) {
            leaving = true
            preparation?.cancel()
            finish()
            return
        }
        leaving = true
        pauseGame()
        val indicator = ProgressBar(this)
        frame.addView(indicator, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
        backup = lifecycleScope.launch {
            try {
                val snapshot = checkpointGalHtml(applicationContext, lease)
                closeReceipt(if (snapshot != null) "已备份此发行版的浏览器存储" else "游戏未写入可备份的浏览器记录")
                finish()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                frame.removeView(indicator)
                AlertDialog.Builder(this@GalLocalHtmlActivity)
                    .setMessage("未能备份浏览器存储。游戏自己的数据仍保留在原位置。")
                    .setCancelable(false)
                    .setPositiveButton("重试备份") { _, _ -> leaving = false; finishWithSnapshot() }
                    .setNeutralButton("继续游戏") { _, _ -> leaving = false; resumeGame() }
                    .setNegativeButton("直接退出") { _, _ -> closeReceipt("退出时未取得浏览器存储备份回执"); finish() }.show()
            }
        }
    }

    private fun showFailure(message: String) {
        if (failed || isFinishing || isDestroyed) return
        failed = true
        leaving = true
        closeReceipt()
        releaseGame()
        AlertDialog.Builder(this).setMessage(message).setCancelable(false)
            .setPositiveButton("返回作品") { _, _ -> finish() }.show()
    }

    private fun closeReceipt(result: String = "游戏会话中断，未取得存档回执") {
        if (!receiptClosed) {
            receiptClosed = true
            session?.finish(result)
        }
    }

    override fun onDestroy() {
        leaving = true
        preparation?.cancel()
        closeReceipt()
        releaseGame()
        super.onDestroy()
    }

    private fun releaseGame() {
        accessWatch?.cancel()
        backup?.cancel()
        assets?.close()
        assets = null
        startupNotice?.dismiss()
        menu?.dismiss()
        val web = gameView
        gameView = null
        web?.let { frame.removeView(it); it.stopLoading(); it.destroy() }
        storage?.close()
        storage = null
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
}

private class GalHtmlResources(
    private val assets: GalHtmlAssets,
    private val host: String,
    private val accessLost: (GalHtmlAccessLost) -> Unit,
) {
    private val policy = "default-src 'self' data: blob:; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:; " +
        "style-src 'self' 'unsafe-inline'; connect-src 'self' blob:; object-src 'none'; frame-src 'none'; " +
        "worker-src blob:; base-uri 'self'; form-action 'none'; frame-ancestors 'none'; webrtc 'block'"
    fun serve(request: WebResourceRequest): WebResourceResponse {
        val uri = request.url
        if (uri.host != host || uri.scheme != "https" || uri.userInfo != null || uri.port != -1 ||
            request.method !in setOf("GET", "HEAD")) return error(403, "Forbidden")
        val parts = uri.pathSegments
        if (parts.isEmpty() || parts.any { it.isEmpty() || it.startsWith('.') || '/' in it || '\\' in it || galRelativePath(it) == null })
            return error(404, "Not Found")
        return try {
            assets.checkAccess()
            val entry = assets.find(parts.joinToString("/")) ?: return error(404, "Not Found")
            val ext = entry.path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
            val mime = when (ext) {
                "html", "htm" -> "text/html"
                "js", "mjs" -> "application/javascript"
                "json" -> "application/json"
                "css" -> "text/css"
                "ks", "tjs", "txt", "csv" -> "text/plain"
                "wasm" -> "application/wasm"
                in galHtmlBlockedExtensions -> return error(403, "Forbidden")
                else -> android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            }
            val size = entry.length
            val rangeHeader = request.requestHeaders.entries.firstOrNull { it.key.equals("range", true) }?.value
            val range = rangeHeader?.let {
                parseRange(it, size) ?: return error(416, "Range Not Satisfiable", mapOf("Content-Range" to "bytes */$size"))
            }
            val length = range?.let { it.last - it.first + 1 } ?: size
            val headers = mutableMapOf("Content-Security-Policy" to policy, "Cache-Control" to "no-store",
                "Referrer-Policy" to "no-referrer", "X-Content-Type-Options" to "nosniff",
                "Accept-Ranges" to "bytes", "Content-Length" to length.toString())
            if (range != null) headers["Content-Range"] = "bytes ${range.first}-${range.last}/$size"
            val stream = if (request.method == "HEAD") ByteArrayInputStream(byteArrayOf())
                else assets.open(entry, range?.first ?: 0L, length)
            WebResourceResponse(mime, null, if (range == null) 200 else 206,
                if (range == null) "OK" else "Partial Content", headers, stream)
        } catch (lost: GalHtmlAccessLost) {
            accessLost(lost)
            error(403, "Forbidden")
        } catch (_: Exception) { error(404, "Not Found") }
    }

    private fun parseRange(header: String, size: Long): LongRange? {
        val match = Regex("bytes=(\\d*)-(\\d*)").matchEntire(header.trim()) ?: return null
        val start = match.groupValues[1]
        val end = match.groupValues[2]
        if (size <= 0) return null
        if (start.isEmpty()) return end.toLongOrNull()?.takeIf { it > 0 }?.let { (size - minOf(it, size)) until size }
        val a = start.toLongOrNull()?.takeIf { it in 0 until size } ?: return null
        val b = if (end.isEmpty()) size - 1 else end.toLongOrNull()?.coerceAtMost(size - 1) ?: return null
        return (a..b).takeUnless { it.isEmpty() }
    }

    private fun error(code: Int, reason: String, headers: Map<String, String> = emptyMap()) =
        WebResourceResponse("text/plain", "UTF-8", code, reason, headers, ByteArrayInputStream(byteArrayOf()))
}
