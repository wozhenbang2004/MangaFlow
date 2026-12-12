package dev.mangaflow.anime.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import dev.mangaflow.anime.cloud.DocumentOrigin
import dev.mangaflow.anime.cloud.isDocumentPage
import dev.mangaflow.anime.cloud.isDocumentShare
import dev.mangaflow.ui.platform.DesktopWebsiteSessionOwner
import dev.mangaflow.ui.platform.DesktopWebsiteSessions
import dev.mangaflow.ui.platform.clearDesktopWebsiteProfile
import dev.mangaflow.ui.platform.initializeJavaFx
import javafx.animation.KeyFrame
import javafx.animation.PauseTransition
import javafx.animation.Timeline
import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.embed.swing.JFXPanel
import javafx.event.ActionEvent
import javafx.event.EventHandler
import javafx.scene.Scene
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.ScrollEvent
import javafx.scene.layout.StackPane
import javafx.scene.web.WebEngine
import javafx.scene.web.WebView
import javafx.util.Duration
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.w3c.dom.events.Event
import org.w3c.dom.events.EventListener
import org.w3c.dom.events.EventTarget
import java.io.File
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

@Composable
internal actual fun DocumentReader(
    url: String,
    reload: Int,
    scan: Int,
    visible: Boolean,
    modifier: Modifier,
    onLink: (String) -> Unit,
    onSnapshot: (String) -> Unit,
    onStatus: (Boolean, String?) -> Unit,
    automatic: Boolean, onFinished: () -> Unit,
) {
    val link = rememberUpdatedState(onLink)
    val snapshot = rememberUpdatedState(onSnapshot)
    val status = rememberUpdatedState(onStatus)
    val finished = rememberUpdatedState(onFinished)
    val reader = remember(url, automatic) {
        runCatching {
            initializeJavaFx()
            DesktopDocument(DocumentOrigin(url, automatic), automatic, { link.value(it) },
                { snapshot.value(it) }, { busy, error -> status.value(busy, error) }, { finished.value() })
        }.getOrNull()
    }
    if (reader == null) {
        LaunchedEffect(url, reload) {
            status.value(false, "无法启动文档阅读器，请重新打开。")
            if (automatic) finished.value()
        }
        return
    }
    DisposableEffect(reader) { onDispose { reader.close() } }
    val initialScan = remember(reader) { scan }
    LaunchedEffect(reader, reload) { reader.load(url) }
    LaunchedEffect(reader, scan) { if (scan != initialScan) reader.scan() }
    if (visible) key(reader) { SwingPanel(factory = { reader.panel }, modifier = modifier) }
}

private class DesktopDocument(
    private val origin: DocumentOrigin,
    private val automatic: Boolean,
    private val onLink: (String) -> Unit,
    private val onSnapshot: (String) -> Unit,
    private val onStatus: (Boolean, String?) -> Unit,
    private val onFinished: () -> Unit,
) : DesktopWebsiteSessionOwner {
    val panel = JFXPanel()
    private val cookies = CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)
    private var previousCookies: CookieHandler? = null
    private var profile: File? = null
    private var engine: WebEngine? = null
    private var document: EventTarget? = null
    private val click = EventListener(::anchorClicked)
    private var gesture: Long? = null
    private var lastSnapshot: String? = null
    private var atEnd = 0
    @Volatile private var disposed = false
    @Volatile private var generation = 0L

    // The editor hydrates after the outer page loads and virtualises long documents.
    private val initial = Timeline(*listOf(1.0, 3.0, 7.0).map {
        KeyFrame(Duration.seconds(it), EventHandler<ActionEvent> { capture() })
    }.toTypedArray())
    private val settled = PauseTransition(Duration.millis(480.0)).apply {
        setOnFinished { capture() }
    }
    private val waitingForDocument = PauseTransition(Duration.seconds(10.0)).apply {
        setOnFinished {
            if (!disposed && !origin.loaded(engine?.location.orEmpty())) {
                status(false, "内嵌资源需要登录或访问权限。")
                finishRead()
            }
        }
    }
    private val sweep = PauseTransition(Duration.seconds(1.0)).apply {
        setOnFinished { advance() }
    }

    private fun advance() {
        val browser = engine ?: return
        if (disposed || !origin.loaded(browser.location.orEmpty())) return
        capture()
        val moved = runCatching { browser.executeScript(documentAdvanceScript) as? Boolean }.getOrNull()
        if (moved == null) {
            sweep.stop()
            status(false, "网盘资源读取中断，请重试。")
            finishRead()
            return
        }
        atEnd = if (moved) 0 else atEnd + 1
        if (atEnd >= 8) {
            finishRead()
        } else {
            sweep.duration = Duration.millis(if (moved) 350.0 else 1_400.0)
            sweep.playFromStart()
        }
    }

    private fun finishRead() { if (automatic) publish(onFinished) }


    private fun publish(action: () -> Unit) {
        val current = generation
        SwingUtilities.invokeLater { if (!disposed && generation == current) action() }
    }

    private fun status(busy: Boolean, error: String? = null) = publish { onStatus(busy, error) }

    fun load(url: String) = Platform.runLater {
        if (disposed) return@runLater
        if (!isDocumentPage(url)) {
            status(false, "请使用金山文档分享地址。")
            return@runLater
        }
        // JavaFX has a process-wide cookie handler. Never interrupt an ongoing account login.
        if (DesktopWebsiteSessions.active != null && DesktopWebsiteSessions.active !== this) {
            status(false, "请先完成其他应用内网页操作，再刷新文档。")
            finishRead()
            return@runLater
        }
        try {
            val browser = engine ?: createEngine()
            browser.load(url)
        } catch (_: Exception) {
            release()
            status(false, "未能打开文档，请刷新重试。")
            finishRead()
        }
    }

    private fun createEngine(): WebEngine {
        DesktopWebsiteSessions.claim(this)
        previousCookies = CookieHandler.getDefault()
        CookieHandler.setDefault(cookies)
        val directory = Files.createTempDirectory("mangaflow-doc-").toFile()
        profile = directory
        val view = WebView()
        val browser = view.engine
        engine = browser
        browser.userDataDirectory = directory
        browser.setCreatePopupHandler { null }
        browser.setOnAlert { }
        view.isContextMenuEnabled = false
        view.addEventFilter(MouseEvent.MOUSE_RELEASED) {
            if (it.button == MouseButton.PRIMARY) {
                gesture = System.nanoTime()
                // Outline clicks may replace the mounted paragraphs without a wheel event.
                if (document != null) settled.playFromStart()
            }
        }
        view.addEventFilter(KeyEvent.KEY_PRESSED) {
            if (it.code == KeyCode.ENTER || it.code == KeyCode.SPACE) gesture = System.nanoTime()
            if (document != null && it.code.isNavigationKey) settled.playFromStart()
        }
        view.addEventFilter(ScrollEvent.SCROLL) { if (document != null) settled.playFromStart() }
        // WebEngine publishes a new location before the worker becomes cancellable.
        // During redirects the worker is already running and the location change is enough.
        fun gate(target: String?) {
            if (!target.isNullOrBlank() && !origin.allows(target)) {
                browser.loadWorker.cancel()
                forward(target)
            }
        }
        browser.locationProperty().addListener { _, _, target ->
            if (engine === browser && !disposed && browser.loadWorker.isRunning) gate(target)
        }
        browser.loadWorker.stateProperty().addListener { _, _, state ->
            if (engine === browser && !disposed) when (state) {
                Worker.State.SCHEDULED -> {
                    detach()
                    status(true)
                }
                Worker.State.RUNNING -> gate(browser.location)
                Worker.State.SUCCEEDED -> {
                    if (origin.allows(browser.location.orEmpty())) {
                        document = browser.document as? EventTarget
                        document?.addEventListener("click", click, true)
                        status(false)
                        if (origin.loaded(browser.location.orEmpty())) {
                            if (automatic) {
                                sweep.duration = Duration.seconds(1.0)
                                sweep.playFromStart()
                            } else initial.playFromStart()
                        } else if (automatic) waitingForDocument.playFromStart()
                    }
                }
                Worker.State.FAILED -> {
                    status(false, "文档加载失败，请检查网络后刷新。")
                    finishRead()
                }
                Worker.State.CANCELLED -> status(false)
                else -> Unit
            }
        }
        panel.scene = if (automatic) Scene(StackPane(view), 860.0, 900.0) else Scene(StackPane(view))
        if (automatic) view.resize(860.0, 900.0)
        return browser
    }

    private fun anchorClicked(event: Event) {
        val browser = engine ?: return
        val anchor = generateSequence(event.target as? Node) { it.parentNode }.filterIsInstance<Element>()
            .firstOrNull { it.tagName.equals("a", true) } ?: return
        val href = anchor.getAttribute("href").orEmpty().trim()
        if (href.isEmpty() || href.startsWith("#")) return
        val base = anchor.baseURI?.takeIf(String::isNotBlank) ?: browser.location
        val target = runCatching { URI(base).resolve(href).toString() }.getOrNull().orEmpty()
        val internal = origin.allows(target)
        if (internal && !anchor.getAttribute("target").equals("_blank", true)) return
        event.preventDefault()
        event.stopPropagation()
        if (!internal) forward(target)
        else if (consumeGesture()) Platform.runLater { if (!disposed && engine === browser) browser.load(target) }
    }

    private fun consumeGesture(): Boolean {
        val start = gesture ?: return false
        gesture = null
        return System.nanoTime() - start in 0L..TimeUnit.SECONDS.toNanos(3)
    }

    private fun forward(url: String) {
        if (consumeGesture() && isDocumentShare(url)) publish { onLink(url) }
        else status(false, if (isDocumentPage(url)) "请单独导入另一份文档。" else "仅支持在文档内打开网盘分享。")
    }

    fun scan() = Platform.runLater { capture(manual = true) }

    private fun capture(manual: Boolean = false) {
        if (disposed) return
        val browser = engine
        if (browser == null || document == null || !origin.loaded(browser.location.orEmpty())) {
            if (manual) status(false, "请在文档正文加载后再试。")
            return
        }
        val json = runCatching { browser.executeScript(if (automatic) automaticDocumentSnapshotScript else documentSnapshotScript) as? String }.getOrNull()
        if (json == null) {
            if (manual || automatic) status(false, "暂时无法读取正文，请重试。")
        } else if (manual || json != lastSnapshot) {
            lastSnapshot = json
            atEnd = 0
            publish { onSnapshot(json) }
        }
    }

    private fun detach() {
        generation++
        initial.stop()
        settled.stop()
        sweep.stop()
        waitingForDocument.stop()
        atEnd = 0
        lastSnapshot = null
        document?.removeEventListener("click", click, true)
        document = null
    }

    private fun release(): Boolean {
        if (DesktopWebsiteSessions.active !== this) return true
        val browser = engine
        engine = null
        var clean = true
        fun clear(action: () -> Unit) {
            try { action() } catch (_: Exception) { clean = false }
        }
        clear { detach() }
        clear { browser?.loadWorker?.cancel() }
        clear { browser?.load(null) }
        clear { panel.scene = null }
        clear { cookies.cookieStore.removeAll() }
        clear { if (CookieHandler.getDefault() === cookies) CookieHandler.setDefault(previousCookies) }
        previousCookies = null
        DesktopWebsiteSessions.release(this)
        profile?.let { if (!clearDesktopWebsiteProfile(it)) clean = false }
        profile = null
        return clean
    }

    fun close() {
        disposed = true
        Platform.runLater { release() }
    }

    override fun closeForReplacement(): Boolean {
        val cleared = release()
        status(false, "已切换至其他应用内网页，完成后可刷新文档。")
        finishRead()
        return cleared
    }
}
