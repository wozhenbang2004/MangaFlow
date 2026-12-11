package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.ui.platform.DesktopWebsiteSessionOwner
import dev.mangaflow.ui.platform.DesktopWebsiteSessions
import dev.mangaflow.ui.platform.clearDesktopWebsiteProfile
import dev.mangaflow.ui.platform.initializeJavaFx
import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.embed.swing.JFXPanel
import javafx.scene.Scene
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.scene.web.WebEngine
import javafx.scene.web.WebView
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

internal actual fun quarkWebLoginSupported(): Boolean = false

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
    val result = remember(url, media) {
        runCatching {
            DesktopGalWebsite(url, media, { allowed.value(it) }, { page.value(it) }, { loading, back -> state.value(loading, back) },
                { address, name, session -> download.value(address, name, session) }, { error.value(it) })
        }
    }
    LaunchedEffect(result) {
        if (result.isFailure) {
            state.value(false, false)
            error.value("无法初始化应用内网页，请重试。")
        }
    }
    val session = result.getOrNull() ?: return
    DisposableEffect(session) { onDispose { session.close() } }
    var observedBack by remember(session) { mutableIntStateOf(backRequest) }
    var observedReload by remember(session) { mutableIntStateOf(reloadRequest) }
    LaunchedEffect(session, backRequest) {
        if (backRequest != observedBack) {
            observedBack = backRequest
            session.goBack()
        }
    }
    LaunchedEffect(session, reloadRequest) {
        if (reloadRequest != observedReload) {
            observedReload = reloadRequest
            session.reload()
        }
    }
    LaunchedEffect(session, navigation) { if (navigation != null) session.navigate(navigation.url) }
    SwingPanel(factory = { session.panel }, modifier = modifier)
}

// The isolated cloud browser can reuse an official account between shares during this app session.
private val cloudWebsiteCookies = CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)

private class DesktopGalWebsite(
    rawUrl: String,
    private val media: WebsiteMedia,
    private val allowPage: (String) -> Boolean,
    private val onPage: (String) -> Unit,
    private val onState: (Boolean, Boolean) -> Unit,
    private val onDownload: (String, String, GalWebsiteDownloadSession?) -> Unit,
    private val onError: (String) -> Unit,
) : DesktopWebsiteSessionOwner {
    val panel = JFXPanel()
    private val initialUrl = requireNotNull(galWebsiteUrl(rawUrl)?.takeIf(allowPage))
    private val cookies = if (media == WebsiteMedia.ANIME) cloudWebsiteCookies
        else CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)
    private var previousCookies: CookieHandler? = null
    private var profile: File? = null
    private var view: WebView? = null
    private var document: EventTarget? = null
    private val clickListener = EventListener(::onClick)
    private var lastPage: String? = null
    private var userAction: Long? = null
    private var cleaningSucceeded = true
    @Volatile private var disposed = false
    @Volatile private var closed = false

    init {
        initializeJavaFx()
        Platform.runLater {
            if (disposed || closed) return@runLater
            try {
                DesktopWebsiteSessions.claim(this)
                previousCookies = CookieHandler.getDefault()
                CookieHandler.setDefault(cookies)
                val directory = Files.createTempDirectory("mangaflow-galgame-web-").toFile()
                profile = directory
                val browser = WebView()
                view = browser
                val engine = browser.engine
                engine.userDataDirectory = directory
                engine.isJavaScriptEnabled = true
                engine.setCreatePopupHandler { null }
                engine.setOnAlert { }
                engine.setOnError { if (acceptsNavigation()) publishError("网页或临时浏览环境未能加载。") }
                browser.addEventFilter(MouseEvent.MOUSE_RELEASED) { event ->
                    if (event.button == MouseButton.PRIMARY) userAction = System.nanoTime()
                }
                browser.addEventFilter(KeyEvent.KEY_PRESSED) { event ->
                    if (event.code == KeyCode.ENTER || event.code == KeyCode.SPACE) userAction = System.nanoTime()
                }
                engine.locationProperty().addListener { _, _, location ->
                    onLocation(engine, location.orEmpty())
                    if (media == WebsiteMedia.ANIME && acceptsNavigation() && !engine.loadWorker.isRunning)
                        galWebsiteUrl(location.orEmpty())?.takeIf(allowPage)?.let { page ->
                            onUi { if (acceptsNavigation()) onPage(page) }
                        }
                }
                engine.loadWorker.stateProperty().addListener { _, _, state -> onLoadState(engine, state) }
                engine.history.currentIndexProperty().addListener { _, _, _ -> publishState(engine) }
                panel.scene = Scene(StackPane(browser))
                val fileName = galWebsiteFileName(initialUrl, media)
                if (fileName == null) engine.load(initialUrl) else publishDownload(initialUrl, fileName)
                publishState(engine)
            } catch (_: Exception) {
                cleanup()
                onUi {
                    onState(false, false)
                    onError("未能打开应用内网页，请重试。")
                }
            }
        }
    }

    private fun acceptsNavigation(): Boolean = !disposed && !closed && DesktopWebsiteSessions.active === this

    private fun hasRecentUserAction(): Boolean = userAction?.let { timestamp ->
        System.nanoTime() - timestamp in 0L..TimeUnit.SECONDS.toNanos(20)
    } == true

    private fun onClick(event: Event) {
        val engine = view?.engine ?: return
        val activeDocument = document ?: return
        if (!acceptsNavigation() || (engine.document as? EventTarget) !== activeDocument) return
        val anchor = generateSequence(event.target as? Node) { it.parentNode }.filterIsInstance<Element>()
            .firstOrNull { it.tagName.equals("a", ignoreCase = true) || it.tagName.equals("area", ignoreCase = true) } ?: return
        val href = anchor.getAttribute("href").orEmpty().trim()
        if (href.isEmpty()) return
        val base = anchor.baseURI?.takeIf { it.isNotBlank() } ?: engine.location
        val resolved = runCatching { URI(base).resolve(href).toString() }.getOrNull()?.let(::galWebsiteUrl)
        if (resolved == null) {
            event.preventDefault()
            if (hasRecentUserAction() && !href.startsWith("javascript:", ignoreCase = true)) publishError("此网页链接不受支持。")
            return
        }
        val urlFile = galWebsiteFileName(resolved, media)
        val explicitFile = anchor.getAttribute("download").orEmpty().let { name ->
            if (!anchor.hasAttribute("download")) null else declaredFileName(resolved, name)
        }
        val file = urlFile ?: explicitFile
        if (file != null) {
            event.preventDefault()
            event.stopPropagation()
            if (hasRecentUserAction()) publishDownload(resolved, file)
        } else if (!allowPage(resolved)) {
            event.preventDefault()
            if (hasRecentUserAction()) publishError("请在浏览器中打开该页面。")
        } else if (anchor.getAttribute("target").equals("_blank", ignoreCase = true)) {
            event.preventDefault()
            if (hasRecentUserAction()) Platform.runLater {
                if (acceptsNavigation() && document === activeDocument) engine.load(resolved)
            }
        }
    }

    private fun declaredFileName(address: String, raw: String): String? {
        val name = raw.trim()
        if (name.length !in 1..160 || name.any { it.isISOControl() || it in "\\/:*?\"<>|" }) return null
        val path = address.toHttpUrlOrNull()?.newBuilder()?.addPathSegment(name)?.build()?.toString() ?: return null
        return galWebsiteFileName(path, media)
    }

    private fun onLocation(engine: WebEngine, candidate: String) {
        if (!acceptsNavigation() || candidate.isBlank() || candidate == "about:blank") return
        val normalized = galWebsiteUrl(candidate)
        if (normalized == null) {
            engine.loadWorker.cancel()
            publishError("网页跳转地址不受支持。")
            return
        }
        val file = galWebsiteFileName(normalized, media)
        if (file == null && allowPage(normalized)) return
        engine.loadWorker.cancel()
        if (file == null) {
            publishError("请在浏览器中打开该页面。")
            return
        }
        if (hasRecentUserAction()) publishDownload(normalized, file)
        publishState(engine)
    }

    private fun onLoadState(engine: WebEngine, state: Worker.State) {
        if (!acceptsNavigation()) return
        when (state) {
            Worker.State.SUCCEEDED -> {
                val location = galWebsiteUrl(engine.location.orEmpty())
                if (location != null && galWebsiteFileName(location, media) == null) {
                    lastPage = location
                    onUi { if (acceptsNavigation()) onPage(location) }
                    detachDocument()
                    document = engine.document as? EventTarget
                    document?.addEventListener("click", clickListener, true)
                }
            }
            Worker.State.FAILED -> publishError("网页未能加载，请检查网络后重试。")
            else -> Unit
        }
        publishState(engine)
    }

    private fun publishState(engine: WebEngine) {
        if (!acceptsNavigation()) return
        val loading = engine.loadWorker.isRunning
        val canGoBack = engine.history.currentIndex > 0
        onUi { if (acceptsNavigation()) onState(loading, canGoBack) }
    }

    private fun publishDownload(url: String, fileName: String) {
        if (!acceptsNavigation()) return
        userAction = null
        val session = GalWebsiteDownloadSession.capture(lastPage, url, view?.engine?.userAgent, ::downloadCookie)
        onUi { if (acceptsNavigation()) onDownload(url, fileName, session) }
    }

    private fun downloadCookie(address: String): String? {
        if (!acceptsNavigation() || CookieHandler.getDefault() !== cookies) return null
        val headers = cookies.get(URI(address), emptyMap())
        return headers.entries.filter { it.key.equals("Cookie", ignoreCase = true) }
            .flatMap { it.value }.filter(String::isNotBlank).joinToString("; ").ifBlank { null }
    }

    private fun publishError(message: String) = onUi { if (acceptsNavigation()) onError(message) }

    private fun detachDocument() {
        document?.removeEventListener("click", clickListener, true)
        document = null
    }

    fun goBack() = Platform.runLater {
        if (!acceptsNavigation()) return@runLater
        val engine = view?.engine ?: return@runLater
        userAction = null
        if (engine.history.currentIndex > 0) engine.history.go(-1)
        publishState(engine)
    }

    fun navigate(url: String) = Platform.runLater {
        if (!acceptsNavigation()) return@runLater
        val address = galWebsiteUrl(url)?.takeIf(allowPage) ?: return@runLater
        userAction = null
        view?.engine?.load(address)
    }

    fun reload() = Platform.runLater {
        if (!acceptsNavigation()) return@runLater
        val engine = view?.engine ?: return@runLater
        userAction = null
        val displayed = galWebsiteUrl(engine.location.orEmpty())?.takeUnless { galWebsiteFileName(it, media) != null }
        if (displayed != null) engine.reload()
        else (lastPage ?: initialUrl).let { page ->
            val fileName = galWebsiteFileName(page, media)
            if (fileName == null) engine.load(page) else publishDownload(page, fileName)
        }
    }

    private fun onUi(action: () -> Unit) {
        SwingUtilities.invokeLater { if (!disposed) action() }
    }

    private fun cleanup(): Boolean {
        if (closed) return cleaningSucceeded
        closed = true
        fun clean(action: () -> Unit) {
            try { action() } catch (_: Exception) { cleaningSucceeded = false }
        }
        val engine = view?.engine
        clean { detachDocument() }
        clean { engine?.loadWorker?.cancel() }
        clean { engine?.load(null) }
        clean { panel.scene = null }
        view = null
        if (media != WebsiteMedia.ANIME) clean { cookies.cookieStore.removeAll() }
        clean {
            if (DesktopWebsiteSessions.active === this && CookieHandler.getDefault() === cookies)
                CookieHandler.setDefault(previousCookies)
        }
        DesktopWebsiteSessions.release(this)
        profile?.let { if (!clearDesktopWebsiteProfile(it)) cleaningSucceeded = false }
        profile = null
        return cleaningSucceeded
    }

    fun close() {
        disposed = true
        Platform.runLater { cleanup() }
    }

    override fun closeForReplacement(): Boolean {
        val cleaned = cleanup()
        onUi {
            onState(false, false)
            onError("应用内网页会话已切换，请重新打开。")
        }
        return cleaned
    }
}
