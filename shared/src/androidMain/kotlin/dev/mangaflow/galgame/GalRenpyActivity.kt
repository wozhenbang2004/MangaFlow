package dev.mangaflow.galgame

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.AndroidLandscapeSystemBars
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class GalRenpyActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper())
    private var host: GalRenpyWeb? = null
    private var payload: GalRenpyPayload? = null
    private var browser: WebView? = null
    private var session: GalHostSession? = null
    private var evidenceDevice: GalEvidenceDevice? = null
    private var saves: GalRenpySaveLease? = null
    private var resumed = false
    private var menuOpen by mutableStateOf(false)
    private var webPaused = false
    private var closing by mutableStateOf(false)
    private var closeIssue by mutableStateOf<String?>(null)
    private var flushId = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val release = intent.getStringExtra(GAL_RENPY_VERSION)?.let(galRenpyReleases::get) ?: run { finish(); return }
        val folder = intent.getStringExtra(GAL_RENPY_FOLDER)
        val gameId = intent.getStringExtra(GAL_RENPY_GAME).orEmpty()
        val title = intent.getStringExtra(GAL_RENPY_TITLE) ?: "Ren’Py 核心"
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = toggleMenu()
        })
        setContent {
            AndroidLandscapeSystemBars()
            MaterialTheme(colorScheme = darkColorScheme()) {
                var attempt by remember { mutableIntStateOf(0) }
                var status by remember { mutableStateOf("核对官方运行时") }
                var fraction by remember { mutableStateOf<Float?>(null) }
                var error by remember { mutableStateOf<String?>(null) }
                var connectionIssue by remember { mutableStateOf(false) }
                var prepared by remember { mutableStateOf<GalRenpyWeb?>(null) }
                var ready by remember { mutableStateOf(false) }
                LaunchedEffect(attempt) {
                    val current = attempt
                    var preparingCore = false
                    error = null
                    connectionIssue = false
                    status = "核对官方运行时"
                    fraction = null
                    ready = false
                    try {
                        val game = folder?.let {
                            status = "核对作品目录与 Ren’Py 版本"
                            recheckGalRenpyGame(applicationContext, it, release)
                        }
                        preparingCore = true
                        status = "准备 Ren’Py ${release.version} 运行组件"
                        val core = prepareGalRenpyCore(applicationContext, release) { message, progress ->
                            main.post { if (current == attempt && preparingCore && !isFinishing && !closing && error == null) {
                                status = message
                                fraction = progress
                            } }
                        }
                        preparingCore = false
                        if (game != null) {
                            require(gameId.isNotBlank()) { "缺少作品标识。" }
                            status = "读取游戏脚本与素材"
                            fraction = null
                            val data = prepareGalRenpyGame(applicationContext, game, core)
                            payload = data
                            status = "核对同版存档与保护快照"
                            val lease = acquireGalRenpySaves(applicationContext, gameId, release.version, data.fingerprint)
                            saves = lease
                            var acquiredHost: GalRenpyWeb? = null
                            val player = try {
                                withContext(Dispatchers.IO) { GalRenpyWeb(core, data, lease.host).also { acquiredHost = it } }
                            } catch (failure: Throwable) {
                                acquiredHost?.close()
                                throw failure
                            }
                            host = player
                            evidenceDevice = withContext(Dispatchers.IO) { galEvidenceDevice(applicationContext) }
                            prepared = player
                        } else {
                            status = "官方 Ren’Py ${release.version} 核心已准备好"
                            ready = true
                        }
                    } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
                        releaseSession("游戏尚未产生存档回执")
                        connectionIssue = preparingCore && (failure is GalCoreOffline || failure.galConnectionFailure())
                        error = when {
                            failure is GalCoreOffline -> failure.galRuntimeMessage("请联网后重试。")
                            connectionIssue -> "未能连接官方运行组件来源，请检查网络后重试。"
                            failure is SecurityException -> "游戏目录访问受限，请重新选择目录并授权。"
                            else -> failure.galRuntimeMessage("无法载入 Ren’Py。请核对发行版、目录权限与本机空间。")
                        }
                    }
                }
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        MotionTextButton(onClick = ::toggleMenu, enabled = !closing) {
                            Text(when {
                                closing -> "正在确认存档…"
                                folder == null || error != null -> "返回"
                                prepared == null -> "取消准备"
                                else -> "菜单"
                            })
                        }
                    }
                    val player = prepared
                    if (player != null && error == null) {
                        AndroidView(factory = {
                            WebView(this@GalRenpyActivity).also { view ->
                                browser = view
                                val edition = "renpy:" + release.version + ":" + checkNotNull(payload).fingerprint
                                session = checkNotNull(evidenceDevice).session(applicationContext, gameId, edition,
                                    galWebViewCore("Ren’Py " + release.version), checkNotNull(folder), GalRunner.RENPY, release.version)
                                webPaused = false
                                updatePlayer()
                                player.connect(view) { reason ->
                                    if (browser === view && error == null) {
                                        browser = null
                                        menuOpen = false
                                        closeIssue = null
                                        closing = false
                                        error = reason
                                        session?.finish("游戏画面中断，未取得存档回执")
                                    }
                                }
                                watchFirstFrame(view) { reason ->
                                    if (!closing && browser === view) {
                                        browser = null
                                        menuOpen = false
                                        error = reason
                                    }
                                }
                            }
                        }, modifier = Modifier.fillMaxSize(), onReset = null, onRelease = { view ->
                            if (browser === view) browser = null
                            runCatching { view.stopLoading(); view.destroy() }
                        })
                    } else Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (error == null && !ready && fraction == null) GalLoadingLine(status)
                            else Text(error ?: status, style = MaterialTheme.typography.titleMedium)
                            if (error == null && !ready) fraction?.let {
                                LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                            }
                            if (ready || error == null) Text("存档按作品内容和 Ren’Py 版本独立保留。重新选择相同发行版可恢复进度。",
                                style = MaterialTheme.typography.bodySmall)
                            if (connectionIssue && error != null) CompositionLocalProvider(LocalMangaContext provides this@GalRenpyActivity) {
                                RecoveryHint(active = true)
                            }
                            if (error != null) MotionTextButton(onClick = {
                                if (error == null || isFinishing || closing) return@MotionTextButton
                                error = null
                                prepared = null
                                releaseSession("重试前未取得存档回执")
                                attempt++
                            }) { Text("重试") }
                        }
                    }
                }
                if (menuOpen && !closing) CompositionLocalProvider(LocalMangaContext provides this@GalRenpyActivity) {
                    GalPanel("游戏菜单", ::dismissMenu, maximumWidth = 440.dp) {
                        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        session?.let { Text(it.timeLabel(), style = MaterialTheme.typography.bodySmall) }
                        Text("退出前请先在游戏里存档。同步会保存已有的存档文件。",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MotionButton(onClick = ::dismissMenu, modifier = Modifier.fillMaxWidth()) { Text("继续游戏") }
                        MotionTextButton(onClick = ::closeGame, modifier = Modifier.fillMaxWidth()) {
                            Text("同步存档并返回作品")
                        }
                    }
                }
                if (closing) CompositionLocalProvider(LocalMangaContext provides this@GalRenpyActivity) {
                    val issue = closeIssue
                    GalPanel(if (issue == null) "正在同步存档" else "退出前检查存档", ::continuePlaying,
                        dismissEnabled = issue != null, maximumWidth = 440.dp) {
                        if (issue == null) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("正在确认本次写入和保护快照。")
                        } else {
                            Text(issue)
                            Text("直接退出可能丢失尚未写入的进度。", style = MaterialTheme.typography.bodySmall)
                            MotionButton(onClick = {
                                if (closeIssue == issue) browser?.let(::resolveExit)
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text("重试同步")
                            }
                            MotionTextButton(onClick = ::continuePlaying, modifier = Modifier.fillMaxWidth()) { Text("继续游戏") }
                            MotionTextButton(onClick = {
                                if (closeIssue == issue) {
                                    session?.finish(issue)
                                    finish()
                                }
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text("直接退出", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun WebView.js(expression: String): String = suspendCancellableCoroutine { continuation ->
        try { evaluateJavascript(expression) { if (continuation.isActive) continuation.resume(it.orEmpty()) } } catch (_: Exception) { if (continuation.isActive) continuation.resume("") }
    }

    private fun watchFirstFrame(view: WebView, failed: (String) -> Unit) = lifecycleScope.launch {
        while (browser === view) {
            if (resumed && hasWindowFocus() && !closing && !menuOpen) {
                when (view.js("window.kayoRenpy && (kayoRenpy.storageError ? -1 : kayoRenpy.frame ? 1 : 0)")) {
                    "-1" -> if (browser === view && !closing) {
                        session?.finish("原有浏览器存档未能读取，游戏启动已中止")
                        failed("未能读取本版存档。原有进度已保留，可以重试。")
                        return@launch
                    }
                    "1" -> if (browser === view && resumed && hasWindowFocus() && !closing && !menuOpen) {
                        session?.firstFrame()
                        while (browser === view) {
                            delay(30_000L)
                            if (browser === view && resumed && !closing && !menuOpen) session?.checkpoint()
                        }
                        return@launch
                    }
                }
            }
            delay(400)
        }
    }

    private fun flush(view: WebView): Int {
        val id = ++flushId
        runCatching { view.evaluateJavascript("if(window.kayoRenpy) kayoRenpy.flush($id);", null) }
        return id
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (browser != null && (event.keyCode == KeyEvent.KEYCODE_BUTTON_START ||
                event.keyCode == KeyEvent.KEYCODE_MENU || (menuOpen && event.keyCode == KeyEvent.KEYCODE_ESCAPE))) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) toggleMenu()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun toggleMenu() {
        if (closing || isFinishing || isDestroyed) return
        if (browser == null) { finish(); return }
        if (menuOpen) dismissMenu() else {
            menuOpen = true
            updatePlayer()
        }
    }

    private fun dismissMenu() {
        if (!menuOpen || closing) return
        menuOpen = false
        updatePlayer()
        browser?.requestFocus()
    }

    private fun updatePlayer() {
        if (isDestroyed) return
        val view = browser ?: return
        val active = resumed && hasWindowFocus() && !closing && !menuOpen && !isFinishing
        session?.setForeground(active)
        view.importantForAccessibility = if (menuOpen || closing) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        view.isFocusable = !menuOpen && !closing
        view.isFocusableInTouchMode = !menuOpen && !closing
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(view, !active)
        // The exit transaction needs the JS event loop until its matching flush is acknowledged.
        val pause = !resumed || menuOpen || closeIssue != null
        if (pause != webPaused) {
            webPaused = pause
            if (pause) view.onPause() else view.onResume()
        }
    }

    private fun closeGame() {
        if (closing || !menuOpen) return
        val view = browser ?: return
        closing = true
        menuOpen = false
        resolveExit(view)
    }

    private fun resolveExit(view: WebView) {
        closeIssue = null
        updatePlayer()
        lifecycleScope.launch {
            val id = flush(view)
            val result = withTimeoutOrNull(6_000L) {
                var reply: String
                do {
                    delay(80)
                    if (browser !== view || !closing) return@withTimeoutOrNull null
                    reply = view.js("window.kayoRenpy && kayoRenpy.result").trim('"')
                } while (!reply.startsWith("$id:") || reply == "$id:waiting")
                reply.substringAfter(':')
            }
            if (browser !== view || !closing || isFinishing || isDestroyed) return@launch
            if (result != "ok") {
                closeIssue = when (result) {
                    "failed" -> "游戏存档写入失败，请检查设备剩余空间。"
                    "unavailable" -> "存档系统尚未就绪，请继续游戏后再试。"
                    else -> "未收到本次存档写入回执。"
                }
                updatePlayer()
                return@launch
            }
            // Only a matching flush can authorize a protection snapshot. A failed copy
            // still leaves the live game and its storage lease available for retry.
            val copy = try {
                checkpointGalRenpySaves(applicationContext, checkNotNull(saves))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (browser === view && closing) {
                    closeIssue = "游戏存储已同步，保护快照未完成。"
                    updatePlayer()
                }
                return@launch
            }
            if (browser !== view || !closing || isFinishing || isDestroyed) return@launch
            session?.finish(if (copy != null) "此版本的浏览器存档已同步并生成保护快照" else "此版本的浏览器存储已同步，暂无存档")
            finish()
        }
    }

    private fun continuePlaying() {
        if (closeIssue == null) return
        closeIssue = null
        closing = false
        updatePlayer()
        browser?.requestFocus()
    }

    private fun releaseSession(result: String) {
        session?.finish(result)
        session = null
        host?.close()
        host = null
        saves?.close()
        saves = null
        payload?.archive?.delete()
        payload = null
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        updatePlayer()
    }
    override fun onResume() {
        super.onResume()
        resumed = true
        updatePlayer()
    }
    override fun onPause() {
        resumed = false
        browser?.let { view -> if (!closing) flush(view) }
        updatePlayer()
        super.onPause()
    }
    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        releaseSession("游戏已关闭，未取得浏览器存档回执")
        super.onDestroy()
    }
}
