package dev.mangaflow.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import javafx.animation.PauseTransition
import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.embed.swing.JFXPanel
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.scene.web.WebView
import javafx.util.Duration
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.CookieStore
import java.net.HttpCookie
import java.net.URI
import java.nio.file.Files
import javax.swing.SwingUtilities

internal actual fun sourceWebsiteLoginSupported(): Boolean = true
internal actual fun wenkuWebsiteLoginSupported(): Boolean = true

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
    val ready = rememberUpdatedState(onReady)
    val loading = rememberUpdatedState(onLoading)
    val credential = rememberUpdatedState(onCredential)
    val error = rememberUpdatedState(onError)
    val result = remember(website, initialUrl) { runCatching {
        DesktopSourceWebsiteSession(website, initialUrl, { ready.value(it) }, { loading.value(it) },
            { credential.value(it) }, { error.value(it) })
    } }
    LaunchedEffect(result) {
        if (result.isFailure) {
            ready.value(false)
            loading.value(false)
            error.value("应用内网页登录未能启动，请重新打开官网。")
        }
    }
    val session = result.getOrNull() ?: return
    DisposableEffect(session) { onDispose { session.close() } }
    LaunchedEffect(session, connectRequest) { if (connectRequest > 0) session.connect() }
    SwingPanel(factory = { session.panel }, modifier = modifier)
}

/** One reviewed origin, one temporary browser store and one confirmation per owner. */
private class DesktopSourceWebsiteSession(
    private val website: ReviewedSourceWebsite,
    initialUrl: String,
    private val onReady: (Boolean) -> Unit,
    private val onLoading: (Boolean) -> Unit,
    private val onCredential: (List<String>) -> Unit,
    private val onError: (String) -> Unit,
) : DesktopWebsiteSessionOwner {
    val panel = JFXPanel()
    private val profile = Files.createTempDirectory("mangaflow-source-login-").toFile()
    private val origin = URI("https://${website.host}/")
    private val networkCookies = CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)
    private val cookieLock = Any()
    private val scriptCookies = CookieManager(object : CookieStore by networkCookies.cookieStore {
        override fun get(uri: URI): MutableList<HttpCookie> =
            networkCookies.cookieStore.get(uri).filterNot { it.isHttpOnly }.toMutableList()

        override fun add(uri: URI, cookie: HttpCookie) {
            if (cookie.isHttpOnly || networkCookies.cookieStore.cookies.any { it.isHttpOnly && it == cookie }) return
            networkCookies.cookieStore.add(uri, cookie)
        }
    }, CookiePolicy.ACCEPT_ORIGINAL_SERVER)

    // JavaFX's CookieJar uses javascripts: for document.cookie on HTTPS pages.
    // Use HTTPS matching for Secure cookies while isolating HttpOnly operations.
    private fun cookieTarget(uri: URI): URI? {
        val target = if (uri.scheme == "javascripts") URI.create("https:" + uri.rawSchemeSpecificPart) else uri
        return target.takeIf { website.allows(it.toString()) }
    }

    private val cookieHandler = object : CookieHandler() {
        override fun get(uri: URI, requestHeaders: MutableMap<String, MutableList<String>>):
            MutableMap<String, MutableList<String>> = synchronized(cookieLock) {
            val target = cookieTarget(uri)
            if (!acceptsPage() || target == null) return@synchronized mutableMapOf()
            val manager = if (uri === target) networkCookies else scriptCookies
            manager.get(target, requestHeaders)
        }

        override fun put(uri: URI, responseHeaders: MutableMap<String, MutableList<String>>) {
            val target = cookieTarget(uri) ?: return
            synchronized(cookieLock) {
                if (!acceptsPage()) return
                val manager = if (uri === target) networkCookies else scriptCookies
                manager.put(target, responseHeaders)
            }
            if (responseHeaders.keys.any { it?.equals("Set-Cookie", ignoreCase = true) == true }) {
                Platform.runLater { if (acceptsPage()) publishReadiness() }
            }
        }
    }
    private var previousCookies: CookieHandler? = null
    private var view: WebView? = null
    private var loadTimeout: PauseTransition? = null
    private var expiry: PauseTransition? = null
    @Volatile private var ownership = 0L
    @Volatile private var disposed = false
    @Volatile private var closed = false
    private var cleanupSucceeded = true

    init {
        initializeJavaFx()
        Platform.runLater {
            if (disposed) return@runLater
            try {
                check(website.allows(initialUrl))
                ownership = DesktopWebsiteSessions.claim(this)
                previousCookies = CookieHandler.getDefault()
                CookieHandler.setDefault(cookieHandler)
                loadTimeout = PauseTransition(Duration.seconds(45.0)).apply {
                    setOnFinished { fail("官网登录页连接超时，请检查网络后重试。") }
                }
                expiry = PauseTransition(Duration.minutes(15.0)).apply {
                    setOnFinished { fail("本次登录已过期，请重新打开官网。") }
                    playFromStart()
                }
                val browser = WebView()
                view = browser
                val engine = browser.engine
                engine.userDataDirectory = profile
                engine.isJavaScriptEnabled = true
                engine.setCreatePopupHandler { null }
                engine.setOnAlert { }
                engine.setOnError { fail("官网页面或临时登录环境未能加载，请重试。") }
                engine.locationProperty().addListener { _, _, url ->
                    if (acceptsPage() && !url.isNullOrBlank() && url != "about:blank" && !website.allows(url))
                        fail("官网页面已离开当前来源，请重新打开登录。")
                }
                engine.loadWorker.stateProperty().addListener { _, _, state ->
                    if (!acceptsPage()) return@addListener
                    when (state) {
                        Worker.State.SCHEDULED -> {
                            loadTimeout?.playFromStart()
                            onUi { if (acceptsResult()) { onReady(false); onLoading(true) } }
                        }
                        Worker.State.SUCCEEDED -> {
                            loadTimeout?.stop()
                            onUi { if (acceptsResult()) onLoading(false) }
                            publishReadiness()
                        }
                        Worker.State.FAILED -> fail("官网登录页未能加载，请检查网络或站点提示后重试。")
                        else -> Unit
                    }
                }
                panel.scene = Scene(StackPane(browser))
                engine.load(initialUrl)
            } catch (_: Exception) {
                if (ownership == 0L) ownership = DesktopWebsiteSessions.generation
                fail("无法打开该来源的官网登录页，请重试。")
            }
        }
    }

    private fun acceptsResult(): Boolean = !disposed && DesktopWebsiteSessions.isCurrent(ownership)
    private fun acceptsPage(): Boolean = acceptsResult() && !closed && DesktopWebsiteSessions.active === this

    private fun credentials(): List<String>? {
        val engine = view?.engine ?: return null
        if (engine.loadWorker.state != Worker.State.SUCCEEDED || !website.allows(engine.location)) return null
        val jar = synchronized(cookieLock) {
            networkCookies.cookieStore.get(origin).filter { cookie ->
                !cookie.hasExpired() && (cookie.path.isNullOrEmpty() || cookie.path == "/") &&
                    cookie.value.length in 1..8_192 &&
                    cookie.value.none { it in '\u0000'..'\u0020' || it == ';' || it == '\u007f' }
            }
        }
        fun read(vararg names: String): String? =
            jar.filter { it.name in names }.map { it.value }.distinct().singleOrNull()
        return when (website) {
            ReviewedSourceWebsite.WENKU8 ->
                read("jieqiUserInfo")?.let { user -> listOf(user, read("PHPSESSID").orEmpty()) }
            ReviewedSourceWebsite.NHENTAI ->
                read("access_token", "__Secure-access_token", "__Host-access_token")?.let(::listOf)
            ReviewedSourceWebsite.EHENTAI -> {
                val id = read("ipb_member_id")?.takeIf { value -> value.all { it in '0'..'9' } }
                val hash = read("ipb_pass_hash")
                if (id == null || hash == null) null
                else listOf(id, hash, read("igneous").orEmpty(), read("star").orEmpty())
            }
        }
    }

    private fun publishReadiness() {
        val ready = credentials() != null
        onUi { if (acceptsResult()) onReady(ready) }
    }

    fun connect() = Platform.runLater {
        if (!acceptsPage()) return@runLater
        val receipt = credentials() ?: run {
            fail("官网登录状态已变化，未收到有效凭据。请重新登录后连接。")
            return@runLater
        }
        val cleared = cleanup()
        onUi {
            if (acceptsResult()) {
                onReady(false)
                onLoading(false)
                if (cleared) onCredential(receipt)
                else onError("临时登录数据未清理完毕，账号尚未保存。")
            }
        }
    }

    private fun fail(message: String) {
        if (closed || disposed) return
        val cleared = cleanup()
        onUi {
            if (acceptsResult()) {
                onReady(false)
                onLoading(false)
                onError(if (cleared) message else "$message 临时登录数据未清理完毕。")
            }
        }
    }

    private fun cleanup(): Boolean {
        if (closed) return cleanupSucceeded
        closed = true
        fun clean(block: () -> Unit) {
            try { block() } catch (_: Exception) { cleanupSucceeded = false }
        }
        clean { loadTimeout?.stop() }
        loadTimeout = null
        clean { expiry?.stop() }
        expiry = null
        val engine = view?.engine
        clean { engine?.loadWorker?.cancel() }
        if (engine != null && engine.location?.let(website::allows) == true)
            runCatching { engine.executeScript("window.localStorage.clear(); window.sessionStorage.clear();") }
        clean { engine?.load(null) }
        clean { panel.scene = null }
        view = null
        clean { synchronized(cookieLock) { networkCookies.cookieStore.removeAll() } }
        clean {
            if (DesktopWebsiteSessions.active === this && CookieHandler.getDefault() === cookieHandler)
                CookieHandler.setDefault(previousCookies)
        }
        DesktopWebsiteSessions.release(this)
        if (!clearDesktopWebsiteProfile(profile)) cleanupSucceeded = false
        return cleanupSucceeded
    }

    fun close() {
        disposed = true
        Platform.runLater { cleanup() }
    }

    override fun closeForReplacement(): Boolean {
        disposed = true
        val cleared = cleanup()
        onUi { onReady(false); onLoading(false); onError("当前登录窗口已关闭，请重新打开官网。") }
        return cleared
    }

    private fun onUi(action: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) action() else SwingUtilities.invokeLater(action)
    }
}
