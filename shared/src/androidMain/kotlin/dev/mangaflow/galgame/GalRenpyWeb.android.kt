package dev.mangaflow.galgame

import android.graphics.Color
import android.net.Uri
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile

/** Only pinned runtime files and the prepared game ZIP have a route on this per-edition origin. */
internal class GalRenpyWeb(core: GalRenpyCore, private val game: GalRenpyPayload, private val host: String) : Closeable {
    private val archive = ZipFile(core.web)
    private val prefix: String

    init {
        try {
            prefix = archive.entries().asSequence().map { it.name }.single {
                it == "web/index.html" || it.endsWith("/web/index.html")
            }.removeSuffix("index.html")
            fun present(name: String) = (archive.getEntry(prefix + name)?.size ?: 0L) > 0L
            val legacy = listOf("index.js", "pyapp-data.js", "pyapp.data", "pythonhome-data.js", "pythonhome.data").all(::present) &&
                (present("index.wasm") || present("index.wasm.gz"))
            val modern = listOf("renpy.js", "renpy-pre.js", "renpy.data").all(::present) &&
                (present("renpy.wasm") || present("renpy.wasm.gz"))
            require(legacy || modern) { "官方归档缺少同版 WebAssembly、Python 数据或启动脚本。" }
            val initializer = requireNotNull(archive.getEntry(prefix + if (modern) "renpy-pre.js" else "index.html")) {
                "官方归档缺少网页核心初始化文件。"
            }
            require(initializer.size in 1L..512_000L && archive.getInputStream(initializer).bufferedReader().use {
                hydrateCallback.containsMatchIn(it.readText())
            }) { "未能核对这个网页核心的存档读取回执。" }
        } catch (failure: Throwable) {
            archive.close()
            throw failure
        }
    }

    fun connect(view: WebView, failed: (String) -> Unit) {
        view.setBackgroundColor(Color.BLACK)
        view.isFocusableInTouchMode = true
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowContentAccess = false
            allowFileAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val uri = request.url
                if (request.method != "GET" || uri.scheme != "https" || uri.encodedAuthority != host) return missing()
                return try { route(uri) ?: missing() } catch (_: Exception) { missing() }
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) failed("启动页面未能载入。")
            }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame || (request.url.host == host && request.url.encodedPath in
                    setOf("/game.zip", "/renpy.wasm", "/index.wasm", "/renpy.js", "/index.js"))) {
                    failed("无法读取同版运行时或作品数据。")
                }
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                failed("游戏渲染进程已结束，可返回游戏库重新运行。")
                return true
            }
        }
        view.loadUrl("https://$host/index.html")
    }

    private fun route(uri: Uri): WebResourceResponse? {
        val name = uri.encodedPath?.removePrefix("/") ?: return null
        if (name == "game.zip") return content("application/zip", game.archive.inputStream(), game.archive.length())
        if (!name.matches(Regex("[A-Za-z0-9_.-]{1,80}")) || name == "service-worker.js") return null
        if (name in setOf("index.wasm.gz", "renpy.wasm.gz")) {
            val gz = archive.getEntry(prefix + name) ?: return null
            return content("application/octet-stream", archive.getInputStream(gz), gz.size)
        }
        if (name in setOf("index.wasm", "renpy.wasm") && archive.getEntry(prefix + name) == null) {
            val gz = archive.getEntry(prefix + name + ".gz") ?: return null
            return content("application/wasm", GZIPInputStream(archive.getInputStream(gz)), -1)
        }
        val mime = when (name.substringAfterLast('.')) {
            "html" -> if (name == "index.html") "text/html" else return null
            "js" -> "application/javascript"
            "wasm" -> "application/wasm"
            "data" -> "application/octet-stream"
            "png" -> "image/png"
            "jpg" -> "image/jpeg"
            "webp" -> "image/webp"
            "json" -> "application/json"
            else -> return null
        }
        val entry = archive.getEntry(prefix + name) ?: return null
        if (entry.isDirectory || entry.size < 0) return null
        if (name == "index.html" || name == "renpy-pre.js") {
            require(entry.size in 1L..512_000L)
            val shell = archive.getInputStream(entry).bufferedReader().use { it.readText() }
            val tracked = hydrateCallback.replace(shell) { call ->
                val error = call.groupValues.drop(1).first { it.isNotEmpty() }
                "${call.value} if (!window.kayoRenpy.storageHydrated($error)) return;"
            }
            if (name == "index.html") require(tracked.contains("</head>"))
            val html = tracked.replace("</head>", "$renpyHostHooks</head>")
                .replace("if (navigator.serviceWorker)", "if (false)")
                .replace("%%TITLE%%", "Ren’Py")
                .toByteArray(Charsets.UTF_8)
            return content(mime, ByteArrayInputStream(html), html.size.toLong())
        }
        return content(mime, archive.getInputStream(entry), entry.size)
    }

    private fun content(mime: String, stream: InputStream, length: Long) = WebResourceResponse(
        mime, if (mime == "text/html" || mime.endsWith("javascript") || mime.endsWith("json")) "UTF-8" else null,
        200, "OK", mapOf("Cache-Control" to "no-store",
            "X-Content-Type-Options" to "nosniff", "Cross-Origin-Opener-Policy" to "same-origin",
            "Cross-Origin-Embedder-Policy" to "require-corp", "Cross-Origin-Resource-Policy" to "same-origin",
            "Referrer-Policy" to "no-referrer", "Content-Security-Policy" to renpyPolicy) +
            (if (length >= 0) mapOf("Content-Length" to length.toString()) else emptyMap()), stream)
    private fun missing() = WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    override fun close() = archive.close()
}

private val hydrateCallback = Regex("""\bFS\.syncfs\(\s*true\s*,\s*(?:function\s*\(\s*([\w$]+)\s*\)|\(?\s*([\w$]+)\s*\)?\s*=>)\s*\{""")

private const val renpyPolicy = "default-src 'none'; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:; " +
    "style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; media-src 'self' blob: data:; " +
    "font-src 'self' blob: data:; connect-src 'self' blob: data:; worker-src blob:; frame-src 'none'; " +
    "object-src 'none'; form-action 'none'; base-uri 'none'"

// Both upstream shells remove #presplash only from their engine's presplashEnd() callback.
// A successful filesystem callback means stored game saves reached IDBFS, not that a manual save was created.
private const val renpyHostHooks = """
<script>
(() => {
    'use strict';
    for (const key of ['RTCPeerConnection', 'webkitRTCPeerConnection', 'WebTransport']) {
        Object.defineProperty(window, key, {value: undefined, configurable: false});
    }
    let presented = false, hydrated = null, seen = false, drawn = false, pending = false, serial = 0, result = 'idle', queue = Promise.resolve();
    const frames = window.requestAnimationFrame.bind(window);
    function present() {
        if (presented || !hydrated || !seen || !drawn || pending || document.getElementById('presplash') || !document.getElementById('canvas')) return;
        pending = true;
        frames(() => {
            pending = false;
            if (!document.getElementById('presplash') && document.getElementById('canvas')) {
                presented = true;
                observer.disconnect();
            }
        });
    }
    const observer = new MutationObserver(changes => {
        if (document.getElementById('presplash')) seen = true;
        for (const event of changes) for (const node of event.removedNodes) {
            if (node.id === 'presplash') seen = true;
        }
        present();
    });
    observer.observe(document, {subtree: true, childList: true});
    for (const [type, methods] of [[window.WebGLRenderingContext, ['drawArrays','drawElements']],
        [window.WebGL2RenderingContext, ['drawArrays','drawElements']], [window.CanvasRenderingContext2D, ['putImageData','drawImage']]]) {
        if (!type) continue;
        for (const key of methods) {
            const draw = type.prototype[key];
            if (typeof draw !== 'function') continue;
            type.prototype[key] = function (...args) {
                const value = draw.apply(this, args);
                if (!presented && this.canvas.id === 'canvas') { drawn = true; present(); }
                return value;
            };
        }
    }
    const api = Object.freeze({
        get frame() { return presented; },
        get storageError() { return hydrated === false; },
        storageHydrated(error) { hydrated = !error; return hydrated; },
        get result() { return serial + ':' + result; },
        flush(id) {
            serial = id;
            result = 'waiting';
            const write = () => new Promise(resolve => {
                try {
                    const fs = typeof FS !== 'undefined' ? FS : window.Module && window.Module.FS;
                    const mount = fs && fs.lookupPath('/home/web_user/.renpy').node.mount;
                    if (!hydrated || !mount || !mount.type || typeof mount.type.syncfs !== 'function') return resolve('unavailable');
                    fs.syncfs(false, error => resolve(error ? 'failed' : 'ok'));
                } catch (e) { resolve('unavailable'); }
            });
            queue = queue.then(write, write).then(value => { if (serial === id) result = value; });
        }
    });
    Object.defineProperty(window, 'kayoRenpy', {value: api, configurable: false});
})();
</script>
"""
