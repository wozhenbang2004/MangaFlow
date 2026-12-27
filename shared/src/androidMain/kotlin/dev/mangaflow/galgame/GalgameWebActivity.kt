package dev.mangaflow.galgame

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.AndroidLandscapeSystemBars
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.text.DateFormat
import java.util.Date
import java.util.WeakHashMap

private enum class PlayerDestination { LIBRARY, RECOVERY }
private enum class SaveAck(val message: String) {
    SYNCED("游戏存储已同步到本机。"),
    FAILED("写入游戏存储失败。"),
    TIMEOUT("写入游戏存储超时，未收到完成回执。"),
    UNAVAILABLE("存档尚未成功载入，未发起写入。"),
    INTERRUPTED("游戏会话中断，未收到写入完成回执。"),
}

class GalgameWebActivity : ComponentActivity() {
    private var preparing: Job? = null
    private var preparingCore by mutableStateOf(false)
    private val downloadProgress = kotlinx.coroutines.flow.MutableStateFlow<Float?>(null)
    private var gameView: WebView? = null
    private var lostView: WebView? = null
    private val releasedViews = WeakHashMap<WebView, Boolean>()
    private var frameJob: Job? = null
    private var session: GalHostSession? = null
    private var evidenceDevice: GalEvidenceDevice? = null
    private var core: GalInstalledWebCore? = null
    private var archive: GalWebGameData? = null
    private var lease by mutableStateOf<GalWebSaveLease?>(null)
    private var error by mutableStateOf<String?>(null)
    private var recovering by mutableStateOf(false)
    private var recoveryBusy by mutableStateOf(false)
    private var recoveryFromPlayer = false
    private var menu by mutableStateOf(false)
    private var focusMenu = false
    private var menuKey: Int? = null
    private var frame by mutableStateOf(false)
    private var saving by mutableStateOf(false)
    private var saveIssue by mutableStateOf<SaveAck?>(null)
    private var saveDestination = PlayerDestination.LIBRARY
    private var resumed = false
    private var flushId = 0
    private var visit by mutableStateOf(0)
    private val tree get() = intent.getStringExtra(GAL_WEB_TREE)
    private val gameId get() = intent.getStringExtra(GAL_WEB_GAME).orEmpty()
    private val gameTitle get() = intent.getStringExtra(GAL_WEB_NAME)?.take(160) ?: "吉里吉里"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    saving -> Unit
                    recovering && recoveryBusy -> Unit
                    recovering -> if (recoveryFromPlayer) enterGame() else finish()
                    tree == null || gameView == null || error != null -> finish()
                    else -> showMenu(!menu)
                }
            }
        })
        setContent {
            AndroidLandscapeSystemBars()
            MaterialTheme(colorScheme = darkColorScheme()) {
                if (tree == null) GalWebCoreManagement(applicationContext, onBack = { finish() })
                else Player()
            }
        }
        if (tree != null) preparePlayer()
    }

    private fun preparePlayer() {
        val folder = tree ?: return
        if (preparing?.isActive == true) return
        error = null
        preparing = lifecycleScope.launch {
            try {
                require(gameId.isNotBlank()) { "缺少游戏库条目。" }
                val data = prepareGalWebGameData(applicationContext, folder)
                archive = data
                if (!galWebCoreVerified(applicationContext)) {
                    preparingCore = true
                    downloadProgress.value = null
                    try {
                        val state = galWebCoreState(applicationContext)
                        val version = galWebCoreVersions.firstOrNull { it.commit == state.requested } ?: galWebCoreVersions.first()
                        selectGalWebCore(applicationContext, version, state.revision) { downloadProgress.value = it }
                    } finally { preparingCore = false }
                }
                var acquired: GalWebSaveLease? = null
                try {
                    val (installed, saves) = withVerifiedGalWebCore(applicationContext) { selected ->
                        selected to acquireGalWebSaveLease(applicationContext, data.sha256, gameId).also { acquired = it }
                    }
                    core = installed
                    evidenceDevice = withContext(Dispatchers.IO) { galEvidenceDevice(applicationContext) }
                    try { recovering = galWebNeedsRecovery(applicationContext, saves, folder, gameId) } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message ?: "本机存档未通过检查。" }
                    lease = saves
                } catch (failure: Throwable) {
                    acquired?.close()
                    throw failure
                }
            } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
                archive?.close()
                archive = null
                error = failure.message?.take(160) ?: "无法打开这个游戏。"
            }
        }
    }

    @Composable
    private fun Player() {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
            val saves = lease
            val failure = error
            when {
                failure != null -> Column(Modifier.align(Alignment.Center).widthIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()).padding(18.dp)) {
                    Text(failure, color = MaterialTheme.colorScheme.error)
                    if (saves == null) MotionButton(onClick = ::preparePlayer) { Text("重试准备游戏") }
                    if (saves != null) MotionTextButton(onClick = {
                        error = null
                        recoveryFromPlayer = false
                        recovering = true
                    }) { Text("查看存档与恢复选项") }
                    MotionTextButton(onClick = { finish() }) { Text("返回游戏库") }
                }
                saves == null -> Column(Modifier.align(Alignment.Center).widthIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(gameTitle, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (preparingCore) {
                        val part by downloadProgress.collectAsState()
                        GalLoadingLine("正在准备吉里吉里核心" + (part?.let { " · ${(it.coerceIn(0f, 1f) * 100).toInt()}%" } ?: "…"))
                    } else GalLoadingLine("正在核对核心、游戏版本和本机存档")
                    MotionTextButton(onClick = { if (lease == null && !isFinishing) finish() }) { Text("取消并返回作品") }
                }
                recovering -> SaveRecovery(saves)
                else -> key(visit) {
                    AndroidView(factory = {
                        val installed = checkNotNull(core)
                        buildGameView(checkNotNull(archive), saves.host, installed).also { web ->
                            session = checkNotNull(evidenceDevice).session(applicationContext, gameId, saves.edition,
                                galKiriWebCoreName(installed), checkNotNull(tree), GalRunner.KIRIKIRI_WEB)
                            gameView = web
                            applyPlayState()
                            observeFirstFrame(web)
                        }
                    }, modifier = Modifier.fillMaxSize(), onReset = null, onRelease = ::releaseView)
                    if (!menu) Surface(Modifier.align(Alignment.TopEnd).padding(6.dp),
                        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface.copy(alpha = .86f)) {
                        MotionTextButton(onClick = { showMenu(true) }) { Text("菜单") }
                    } else {
                        Box(Modifier.fillMaxSize().pointerInput(saving) { detectTapGestures { if (!saving) showMenu(false) } })
                        SessionMenu(Modifier.align(Alignment.CenterEnd))
                    }
                }
            }
        }
    }

    @Composable
    private fun SessionMenu(modifier: Modifier) {
        Surface(modifier.widthIn(max = 360.dp).fillMaxWidth().fillMaxHeight(), tonalElevation = 6.dp) {
            val focus = remember { FocusRequester() }
            val issue = saveIssue
            val owner = session
            val destination = saveDestination
            val recovery = destination == PlayerDestination.RECOVERY
            var confirm by remember(issue) { mutableStateOf(false) }
            BoxWithConstraints {
                val short = maxHeight < 340.dp
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(if (short) 10.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 8.dp)) {
                    Text(gameTitle, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                        maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis)
                    owner?.let { Text(it.timeLabel(), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (saving) {
                        GalLoadingLine("正在等待本机存档写入回执")
                    } else {
                        MotionButton(onClick = { showMenu(false) },
                            modifier = Modifier.fillMaxWidth().focusRequester(focus)) { Text("继续游戏") }
                        LaunchedEffect(issue) { if (focusMenu) focus.requestFocus() }
                        if (issue == null) {
                            if (frame) Text("退出前请先在游戏里存档。同步只写入已有的存档文件。",
                                style = MaterialTheme.typography.bodySmall)
                            MotionTextButton(onClick = { leavePlayer(PlayerDestination.LIBRARY) }, modifier = Modifier.fillMaxWidth()) {
                                Text("同步存档并返回作品")
                            }
                            MotionTextButton(onClick = { leavePlayer(PlayerDestination.RECOVERY) }, modifier = Modifier.fillMaxWidth()) {
                                Text("同步并结束游玩，查看恢复选项")
                            }
                        } else {
                            Text(issue.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                color = MaterialTheme.colorScheme.error)
                            MotionTextButton(onClick = { leavePlayer(destination) }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (recovery) "重试同步并查看恢复选项" else "重试同步并返回作品")
                            }
                            if (confirm) Text("未写入的进度可能丢失，本次存档将标记为未确认。",
                                style = MaterialTheme.typography.bodySmall)
                            val confirmed = confirm
                            key(confirmed) {
                                MotionTextButton(onClick = {
                                    if (!confirmed) confirm = true
                                    else if (!saving && owner != null && session === owner && saveIssue == issue &&
                                        saveDestination == destination && menu && !isFinishing && !isDestroyed) completePlayer(destination, issue)
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Text(when {
                                        !confirmed -> "不再等待写入…"
                                        recovery -> "结束当前会话并查看恢复选项"
                                        else -> "退出并保留未确认记录"
                                    }, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun enterGame() {
        if (!recovering || recoveryBusy || isFinishing || isDestroyed) return
        lease?.let { reviewedGalWebSaves(applicationContext, it) }
        visit++
        recovering = false
        recoveryFromPlayer = false
        menu = false
        frame = false
        saveIssue = null
    }

    @Composable
    private fun SaveRecovery(saves: GalWebSaveLease) {
        val scope = rememberCoroutineScope()
        var oldTree by remember { mutableStateOf(tree.orEmpty()) }
        var oldId by remember { mutableStateOf(gameId) }
        var backups by remember(saves) { mutableStateOf(emptyMap<File, String>()) }
        var revisions by remember(saves) { mutableStateOf(0) }
        var searching by remember { mutableStateOf(false) }
        val busy = recoveryBusy
        var matches by remember { mutableStateOf(emptyList<String>()) }
        var message by remember { mutableStateOf<String?>(null) }
        var selection by remember(saves) { mutableStateOf<File?>(null) }
        var legacy by remember { mutableStateOf(false) }
        fun canAct() = recovering && !recoveryBusy && lease === saves && !isFinishing && !isDestroyed
        fun clearChoice() {
            legacy = false
            selection = null
            matches = emptyList()
            message = null
        }
        BackHandler(enabled = legacy || selection != null) { if (canAct()) clearChoice() }
        LaunchedEffect(saves, revisions) {
            val revision = revisions
            try {
                val rows = withContext(Dispatchers.IO) {
                    val format = DateFormat.getDateTimeInstance()
                    galWebSnapshots(applicationContext, saves).associateWith { format.format(Date(it.lastModified())) }
                }
                if (revision == revisions) backups = rows
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (revision == revisions) message = if (revision == 0) "无法读取这份发行版的快照。" else "存档已恢复，快照列表暂时无法刷新。"
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("恢复内置存档", style = MaterialTheme.typography.titleLarge)
            Text("恢复前会先备份现有存档。旧版只记录了授权目录和游戏库条目，选用旧存档时请确认游戏版本一致。",
                style = MaterialTheme.typography.bodySmall)
            if (legacy) {
                OutlinedTextField(oldTree, { if (canAct()) { oldTree = it; message = null } }, enabled = !busy, label = { Text("旧目录 URI") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(oldId, { if (canAct()) { oldId = it; matches = emptyList(); message = null } }, enabled = !busy, label = { Text("旧游戏库条目 ID") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                MotionTextButton(onClick = {
                    if (!canAct() || !legacy) return@MotionTextButton
                    recoveryBusy = true
                    searching = true
                    matches = emptyList()
                    message = null
                    scope.launch {
                        try {
                            matches = findLegacyGalWebTrees(applicationContext, oldId.trim(), oldTree)
                            if (matches.isEmpty()) message = "当前授权和已登记的旧目录里未找到对应存档。"
                        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { message = failure.galRuntimeMessage("无法检查旧存档。") }
                        finally { recoveryBusy = false; searching = false }
                    }
                }, enabled = !busy) { Text(if (searching) "正在查找旧存档" else "在已授权的目录中查找") }
                matches.forEach { found ->
                    MotionTextButton(onClick = { if (canAct() && found in matches) oldTree = found }, enabled = !busy) { Text(Uri.decode(found)) }
                }
            } else {
                MotionTextButton(onClick = { if (canAct()) { clearChoice(); legacy = true } }, enabled = !busy) { Text("查找旧版存档") }
                for ((file, time) in backups) key(file) {
                    val chosen = selection == file
                    MotionTextButton(onClick = { if (canAct() && !legacy && file in backups) { selection = file; message = null } },
                        modifier = Modifier.semantics { selected = chosen }, enabled = !busy) {
                        Text((if (chosen) "已选择" else "快照") + " · " + time)
                    }
                }
            }
            val picked = selection
            val fromLegacy = legacy
            val treeKey = oldTree.trim()
            val id = oldId.trim()
            if (fromLegacy || picked != null) key(picked, fromLegacy, treeKey, id) {
                if (picked != null) Text("将恢复至 " + backups[picked].orEmpty(), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                MotionButton(enabled = !busy, onClick = {
                    if (!canAct() || selection != picked || legacy != fromLegacy || treeKey != oldTree.trim() || id != oldId.trim()) return@MotionButton
                    recoveryBusy = true
                    message = null
                    scope.launch {
                        try {
                            if (fromLegacy) recoverLegacyGalWebSave(applicationContext, saves, treeKey, id)
                            else restoreGalWebSnapshot(applicationContext, saves, checkNotNull(picked))
                            clearChoice()
                            message = "存档已恢复到这份发行版。"
                            backups = emptyMap()
                            revisions++
                        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { message = failure.galRuntimeMessage("未能恢复存档。") }
                        finally { recoveryBusy = false }
                    }
                }) { Text(if (busy && !searching) "恢复中" else "备份现有存档并恢复所选内容") }
                MotionTextButton(onClick = { if (canAct()) clearChoice() }, enabled = !busy) { Text("取消选择") }
            }
            message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            MotionButton(onClick = ::enterGame, enabled = !busy) { Text("进入游戏") }
            MotionTextButton(onClick = { if (canAct()) finish() }, enabled = !busy) { Text("返回游戏库") }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (tree != null && !recovering && gameView != null && error == null) {
            val toggle = event.keyCode == KeyEvent.KEYCODE_BUTTON_START || event.keyCode == KeyEvent.KEYCODE_MENU ||
                event.keyCode == KeyEvent.KEYCODE_ESCAPE || menu && event.keyCode == KeyEvent.KEYCODE_BUTTON_B
            if (toggle) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !saving) menuKey = event.keyCode
                if (event.action == KeyEvent.ACTION_UP) {
                    val accepted = menuKey == event.keyCode && !event.isCanceled
                    menuKey = null
                    if (accepted && !saving) showMenu(!menu, fromKeys = true)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun showMenu(open: Boolean, fromKeys: Boolean = false) {
        if (saving || recovering || session == null || isFinishing || isDestroyed) return
        menuKey = null
        menu = open
        focusMenu = open && fromKeys
        if (!open) saveIssue = null
        applyPlayState()
        if (!open) gameView?.requestFocus()
    }

    private val playing: Boolean get() = resumed && hasWindowFocus() && !menu && !recovering && !saving &&
        error == null && !isFinishing && !isDestroyed

    private fun applyPlayState() {
        val web = gameView ?: return
        if (lostView === web) return
        val active = playing
        session?.setForeground(active)
        web.importantForAccessibility = if (menu || recovering) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        web.isFocusable = !menu && !recovering
        web.isFocusableInTouchMode = !menu && !recovering
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(web, !active)
        // The engine's pause gate stops input, animation, sound and foreground time.
        // Keep WebView's JS event loop available for the matching IndexedDB callback.
        val runCallbacks = active || saving && resumed
        if (runCallbacks) web.onResume()
        web.evaluateJavascript("window.kayoGalHost && kayoGalHost.pause(" + !active + ")", null)
        if (!runCallbacks) web.onPause()
    }

    private fun observeFirstFrame(web: WebView) {
        frameJob?.cancel()
        frameJob = lifecycleScope.launch {
            var checkpoint = SystemClock.elapsedRealtime()
            while (gameView === web && lostView !== web && error == null) {
                if (playing) {
                    val state = js(web, "window.kayoGalHost ? (kayoGalHost.error || (kayoGalHost.drawn ? 'frame' : 'loading')) : 'loading'")
                    if (state == "\"frame\"" && !frame) {
                        val visual = kotlinx.coroutines.CompletableDeferred<Unit>()
                        web.postVisualStateCallback(visit.toLong(), object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) { visual.complete(Unit) }
                        })
                        visual.await()
                        // The next attached, visible draw contains that submitted canvas state.
                        val listener = object : ViewTreeObserver.OnDrawListener {
                            override fun onDraw() {
                                if (gameView === web && playing && web.isShown && web.isAttachedToWindow && !frame) {
                                    frame = true
                                    session?.firstFrame()
                                }
                                web.post { if (web.viewTreeObserver.isAlive) web.viewTreeObserver.removeOnDrawListener(this) }
                            }
                        }
                        if (web.viewTreeObserver.isAlive) { web.viewTreeObserver.addOnDrawListener(listener); web.invalidate() }
                    } else if (state !in listOf("\"frame\"", "\"loading\"", "null")) {
                        fail(web, state.removeSurrounding("\"").take(140))
                        return@launch
                    }
                    if (frame && SystemClock.elapsedRealtime() - checkpoint >= 30_000L) {
                        session?.checkpoint()
                        checkpoint = SystemClock.elapsedRealtime()
                    }
                }
                delay(if (frame) 1_500 else 250)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) menuKey = null
        applyPlayState()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        applyPlayState()
    }

    override fun onPause() {
        resumed = false
        menuKey = null
        applyPlayState()
        val web = gameView
        if (web != null && web !== lostView && !saving && session != null) {
            web.evaluateJavascript("window.kayoGalHost && kayoGalHost.flush(" + ++flushId + ")", null)
        }
        super.onPause()
    }

    private fun leavePlayer(destination: PlayerDestination) {
        val web = gameView ?: return
        val owner = session ?: return
        if (saving || !menu || recovering || error != null || isFinishing || isDestroyed) return
        menuKey = null
        saveDestination = destination
        saving = true
        saveIssue = null
        applyPlayState()
        val token = ++flushId
        lifecycleScope.launch {
            val ack = try {
                withTimeoutOrNull(6_000L) {
                    if (js(web, "typeof window.kayoGalHost === 'object'") != "true") return@withTimeoutOrNull SaveAck.UNAVAILABLE
                    js(web, "kayoGalHost.flush($token)")
                    var reply: SaveAck? = null
                    while (reply == null) {
                        if (gameView !== web || web === lostView) return@withTimeoutOrNull SaveAck.INTERRUPTED
                        val state = js(web, "kayoGalHost.sync").removeSurrounding("\"")
                        reply = when (state) {
                            "$token:ok" -> SaveAck.SYNCED
                            "$token:failed" -> SaveAck.FAILED
                            "$token:unavailable" -> SaveAck.UNAVAILABLE
                            else -> null
                        }
                        if (reply == null) delay(70)
                    }
                    reply
                } ?: SaveAck.TIMEOUT
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { SaveAck.INTERRUPTED }
            if (gameView !== web || session !== owner || flushId != token || !saving || isFinishing || isDestroyed) return@launch
            saving = false
            applyPlayState()
            if (ack == SaveAck.SYNCED) completePlayer(destination, ack)
            else saveIssue = ack
        }
    }

    private fun completePlayer(destination: PlayerDestination, ack: SaveAck) {
        menuKey = null
        session?.finish(ack.message)
        session = null
        frameJob?.cancel()
        if (destination == PlayerDestination.LIBRARY) finish() else {
            frame = false
            recoveryFromPlayer = true
            recovering = true
        }
    }

    private fun fail(web: WebView, message: String) {
        if (gameView !== web || error != null) return
        session?.finish(message + " " + SaveAck.INTERRUPTED.message)
        session = null
        error = message
        saving = false
        frameJob?.cancel()
        applyPlayState()
    }

    private fun buildGameView(data: GalWebGameData, host: String, installed: GalInstalledWebCore): WebView {
        val web = WebView(this)
        web.setBackgroundColor(android.graphics.Color.BLACK)
        web.isFocusableInTouchMode = true
        web.settings.apply {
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
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: android.webkit.PermissionRequest) = request.deny()
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val url = request.url
                if (request.method != "GET" || !galWebOrigin(url, host)) return blockedGalWebRequest()
                val path = url.encodedPath?.removePrefix("/") ?: return blockedGalWebRequest()
                return try {
                    if (path == "data.xp3") return respondGalWeb("application/octet-stream", data.open(), data.length)
                    val asset = installed.assets[path] ?: return blockedGalWebRequest()
                    val file = File(installed.directory, path)
                    if (path == "index.html") {
                        val html = galWebSessionHtml(file.readText()).encodeToByteArray()
                        respondGalWeb(asset.mime, ByteArrayInputStream(html), html.size.toLong())
                    } else respondGalWeb(asset.mime, file.inputStream().buffered(), asset.bytes)
                } catch (_: Exception) { blockedGalWebRequest() }
            }
            override fun onPageFinished(view: WebView, url: String?) {
                if (gameView === view && url == "https://$host/index.html") applyPlayState()
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) fail(view, "内置播放器加载失败，请重新打开游戏。")
            }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                val path = request.url.encodedPath?.removePrefix("/")
                if (galWebOrigin(request.url, host) && (path == "data.xp3" || path in installed.assets)) {
                    fail(view, "内置播放器无法读取游戏包、核心或该版本的存档接口。")
                }
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                lostView = view
                fail(view, "游戏渲染进程已中断。")
                return true
            }
        }
        web.loadUrl("https://$host/index.html")
        return web
    }

    override fun onDestroy() {
        frameJob?.cancel()
        session?.finish((saveIssue ?: SaveAck.INTERRUPTED).message)
        session = null
        super.onDestroy()
        gameView?.let { web ->
            (web.parent as? ViewGroup)?.removeView(web)
            releaseView(web)
        }
        lease?.close()
        archive?.close()
        archive = null
    }

    private fun releaseView(web: WebView) {
        if (releasedViews.put(web, true) != null) return
        if (gameView === web) {
            frameJob?.cancel()
            gameView = null
        }
        if (lostView !== web) web.stopLoading()
        web.destroy()
        if (lostView === web) lostView = null
    }
}

private fun galWebOrigin(url: Uri, host: String) = url.scheme == "https" && url.host == host &&
    url.port == -1 && url.encodedUserInfo == null && url.encodedQuery == null

private fun respondGalWeb(mime: String, stream: InputStream, length: Long) = WebResourceResponse(
    mime, if (mime == "text/html" || mime == "application/javascript") "UTF-8" else null, 200, "OK",
    mapOf("Content-Length" to length.toString(), "Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff",
        "X-DNS-Prefetch-Control" to "off", "Content-Security-Policy" to GAL_WEB_CSP), stream)

private fun blockedGalWebRequest() = WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
    mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0)))

private const val GAL_WEB_CSP =
    "default-src 'none'; script-src 'self' 'unsafe-inline' 'unsafe-eval'; style-src 'unsafe-inline'; " +
        "img-src 'self' data: blob:; connect-src 'self'; media-src 'self' blob: data:; " +
        "font-src 'self' data:; worker-src 'none'; object-src 'none'; frame-src 'none'; " +
        "base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
