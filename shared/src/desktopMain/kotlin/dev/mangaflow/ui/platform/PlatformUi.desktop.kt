package dev.mangaflow.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import coil3.BitmapImage
import coil3.Image
import coil3.request.ImageRequest
import dev.mangaflow.account.CopyWebsiteEndpoints
import dev.mangaflow.platform.PlatformContext
import javafx.application.Platform
import javafx.beans.value.ChangeListener
import javafx.concurrent.Worker
import javafx.embed.swing.JFXPanel
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.scene.media.Media
import javafx.scene.media.MediaPlayer
import javafx.scene.media.MediaView
import javafx.scene.web.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import netscape.javascript.JSObject
import java.awt.Desktop
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.util.Comparator
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import javax.swing.JOptionPane
import javax.swing.SwingUtilities

private val fxLock = Any()
private var fxInitialized = false
internal fun initializeJavaFx() {
    synchronized(fxLock) {
        if (fxInitialized) return
        try { Platform.startup { Platform.setImplicitExit(false) } }
        catch (alreadyStarted: IllegalStateException) { Platform.setImplicitExit(false) }
        fxInitialized = true
    }
}
// Accessed only on Swing's event dispatch thread; separate import/export locations.
private var lastOpenDirectory: File? = null
private var lastSaveDirectory: File? = null

private fun desktopDialogOwner(): Window? {
    val focus = KeyboardFocusManager.getCurrentKeyboardFocusManager()
    return focus.activeWindow?.takeIf { it.isShowing }
        ?: focus.focusedWindow?.takeIf { it.isShowing }
        ?: Window.getWindows().lastOrNull { it.isShowing && it.owner == null }
}

private fun JFileChooser.configureDocumentTypes(mimeTypes: Array<String>) {
    val types = mimeTypes.map { it.substringBefore(';').trim().lowercase() }.toSet()
    val books = "application/epub+zip" in types
    val videos = "video/*" in types && "image/*" !in types
    val filter = when {
        videos -> FileNameExtensionFilter("本机视频", "mp4", "m4v", "mov", "mkv", "webm", "ts")
        books -> FileNameExtensionFilter("电子书 · EPUB / TXT", "epub", "txt")
        types.any { it in setOf("application/zip", "application/x-zip-compressed",
            "application/x-cbz", "application/vnd.comicbook+zip") } ->
            FileNameExtensionFilter("ZIP / CBZ 漫画", "zip", "cbz")
        "application/pdf" in types -> FileNameExtensionFilter("PDF 漫画", "pdf")
        "text/csv" in types -> FileNameExtensionFilter("游戏库 · JSON / CSV", "json", "csv")
        "application/json" in types -> FileNameExtensionFilter("JSON 文本", "json", "txt")
        types.any { it == "application/javascript" || it == "text/javascript" } ->
            FileNameExtensionFilter("JS 漫画源", "js")
        else -> null
    }
    if (filter != null) {
        addChoosableFileFilter(filter)
        // Wildcard/octet-stream/plain-text requests can contain valid files with other suffixes.
        fileFilter = if (books || videos || types.size == 1 && types.first() in setOf("application/pdf", "application/json",
            "application/javascript", "text/javascript")) filter else acceptAllFileFilter
    }
}

@Composable
actual fun rememberDocumentPicker(kind: DocumentPickerKind, onResult: (List<String>) -> Unit): DocumentPickerLauncher {
    val latest = rememberUpdatedState(onResult)
    val scope = rememberCoroutineScope()
    return remember(kind) {
        DocumentPickerLauncher { mimeTypes, name ->
            SwingUtilities.invokeLater {
                val result = runCatching {
                    val owner = desktopDialogOwner()
                    val chooser = JFileChooser(lastOpenDirectory?.takeIf { it.isDirectory }).apply {
                        val types = mimeTypes.map { it.substringBefore(';').trim().lowercase() }.toSet()
                        dialogTitle = when {
                            kind == DocumentPickerKind.FOLDER -> "选择文件夹"
                            "application/epub+zip" in types -> "导入本地轻小说"
                            types.any { it == "application/x-cbz" || it == "application/vnd.comicbook+zip" } -> "导入本地漫画"
                            types.any { it == "application/zip" || it == "application/x-zip-compressed" } -> "选择压缩包"
                            "application/pdf" in types -> "导入 PDF 漫画"
                            "image/*" in types && "video/*" in types -> "选择壁纸"
                            "video/*" in types -> "选择本机视频"
                            "image/*" in types -> "选择图片"
                            "text/csv" in types -> "导入游戏库"
                            "application/json" in types -> "导入阅读备份"
                            else -> "选择文件"
                        }
                        approveButtonText = if (kind == DocumentPickerKind.FOLDER) "导入文件夹" else "选择"
                        isMultiSelectionEnabled = kind == DocumentPickerKind.OPEN_MULTIPLE
                        fileSelectionMode = if (kind == DocumentPickerKind.FOLDER) JFileChooser.DIRECTORIES_ONLY else JFileChooser.FILES_ONLY
                        if (kind != DocumentPickerKind.FOLDER) configureDocumentTypes(mimeTypes)
                        if (name != null) selectedFile = File(name)
                    }
                    val choice = chooser.showOpenDialog(owner)
                    lastOpenDirectory = chooser.currentDirectory
                    if (choice == JFileChooser.APPROVE_OPTION) {
                        val files = if (kind == DocumentPickerKind.OPEN_MULTIPLE) chooser.selectedFiles.toList() else listOf(chooser.selectedFile)
                        files.map { it.toURI().toString() }
                    } else emptyList()
                }
                if (result.isFailure) PlatformNotices.show("无法打开文件选择器，请重试。")
                scope.launch { latest.value(result.getOrDefault(emptyList())) }
            }
        }
    }
}

private data class BackupFileStamp(val key: Any?, val size: Long, val modified: FileTime, val created: FileTime)
private class BackupFileSelection(val path: Path, val stamp: BackupFileStamp?)
private class BackupFileChanged : Exception()

private fun backupFileStamp(path: Path): BackupFileStamp? {
    val attributes = try {
        Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    } catch (_: java.nio.file.NoSuchFileException) { return null }
    if (!attributes.isRegularFile) throw BackupFileChanged()
    return BackupFileStamp(attributes.fileKey(), attributes.size(), attributes.lastModifiedTime(), attributes.creationTime())
}

@Composable
actual fun rememberTextDocumentSaver(onResult: (DocumentSaveResult) -> Unit): TextDocumentSaver {
    val latest = rememberUpdatedState(onResult)
    val scope = rememberCoroutineScope()
    return remember { TextDocumentSaver { name, text ->
        SwingUtilities.invokeLater {
            val selection = runCatching {
                val owner = desktopDialogOwner()
                val chooser = JFileChooser(lastSaveDirectory?.takeIf { it.isDirectory }).apply {
                    dialogTitle = "导出备份"
                    approveButtonText = "保存备份"
                    addChoosableFileFilter(FileNameExtensionFilter("JSON 备份", "json"))
                    selectedFile = File(currentDirectory, File(name).name)
                }
                val choice = chooser.showSaveDialog(owner)
                lastSaveDirectory = chooser.currentDirectory
                if (choice != JFileChooser.APPROVE_OPTION) null
                else {
                    val target = chooser.selectedFile.toPath().toAbsolutePath()
                    val stamp = backupFileStamp(target)
                    if (stamp == null || JOptionPane.showConfirmDialog(owner, "替换现有文件？未导出的内容不会保留。", "导出备份",
                            JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) BackupFileSelection(target, stamp)
                    else null
                }
            }
            val file = selection.getOrNull()
            if (selection.isFailure) scope.launch {
                latest.value(DocumentSaveResult(false, "无法使用此保存位置，请改选普通文件。"))
            }
            else if (file == null) scope.launch { latest.value(DocumentSaveResult(false)) }
            else scope.launch {
                val result = runCatching { withContext(Dispatchers.IO) {
                    val target = file.path
                    val temporary = Files.createTempFile(target.parent, ".mangaflow-export-", ".json")
                    try {
                        Files.newBufferedWriter(temporary, StandardCharsets.UTF_8).use { it.write(text) }
                        // An approval applies only to the inspected file. A new export never requests replacement.
                        val reviewed = file.stamp
                        if (reviewed == null) Files.move(temporary, target)
                        else {
                            if (backupFileStamp(target) != reviewed) throw BackupFileChanged()
                            try {
                                Files.move(temporary, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                                if (backupFileStamp(target) != reviewed) throw BackupFileChanged()
                                Files.move(temporary, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                            }
                        }
                    } finally { Files.deleteIfExists(temporary) }
                } }
                latest.value(when (result.exceptionOrNull()) {
                    null -> DocumentSaveResult(true)
                    is BackupFileChanged, is java.nio.file.FileAlreadyExistsException ->
                        DocumentSaveResult(false, "目标文件已变化，请重新选择保存位置。")
                    else -> DocumentSaveResult(false, "备份导出失败，请检查文件权限与可用空间。")
                })
            }
        }
    } }
}

private fun documentPath(uri: String): Path = if (uri.startsWith("file:")) Path.of(URI(uri)) else Path.of(uri)
actual suspend fun readDocumentText(context: PlatformContext, uri: String, maxBytes: Int): String = withContext(Dispatchers.IO) {
    val path = documentPath(uri)
    require(Files.size(path) <= maxBytes) { "备份文件过大或格式异常" }
    Files.newInputStream(path).use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16384)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= maxBytes) { "备份文件过大或格式异常" }
            output.write(buffer, 0, count)
        }
        output.toByteArray().decodeToString()
    }
}
actual suspend fun writeDocumentText(context: PlatformContext, uri: String, text: String): Unit = withContext(Dispatchers.IO) {
    Files.newBufferedWriter(documentPath(uri), StandardCharsets.UTF_8).use { it.write(text) }
}
actual fun documentName(context: PlatformContext, uri: String): String =
    runCatching { documentPath(uri).fileName.toString() }.getOrDefault("本地漫画")
actual fun releasePickedDocuments(uris: List<String>) = Unit
actual fun copyText(context: PlatformContext, label: String, text: String): Boolean =
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null); true }.getOrDefault(false)
actual fun showPlatformMessage(context: PlatformContext, text: String) { PlatformNotices.show(text) }
actual fun notificationsEnabled(context: PlatformContext): Boolean = SystemTray.isSupported()
actual suspend fun queryNotificationsEnabled(context: PlatformContext): Boolean = notificationsEnabled(context)
internal actual suspend fun queryUpdateReminderAccess(context: PlatformContext): UpdateReminderAccess =
    if (queryNotificationsEnabled(context)) UpdateReminderAccess.ENABLED else UpdateReminderAccess.UNAVAILABLE

actual fun openNotificationSettings(context: PlatformContext): Boolean = runCatching {
    ProcessBuilder("cmd", "/c", "start", "", "ms-settings:notifications").start()
    true
}.getOrDefault(false)

actual fun openUrl(context: PlatformContext, url: String): Boolean = runCatching {
    val uri = URI(url)
    require(uri.scheme == "https" || uri.scheme == "http")
    require(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
    Desktop.getDesktop().browse(uri); true
}.getOrDefault(false)
actual val modernPlatformBlur: Boolean get() = true
actual fun ImageRequest.Builder.softwareBitmap(): ImageRequest.Builder = this
actual fun imagePixelAt(image: Image, x: Int, y: Int): Int? = runCatching { (image as? BitmapImage)?.bitmap?.getColor(x, y) }.getOrNull()
@Composable
actual fun SystemBarAppearance(lightStatus: Boolean, lightNavigation: Boolean, active: Boolean) = Unit
actual fun availableCommentTextTool(context: PlatformContext, text: String, tool: CommentTextTool): Boolean =
    tool == CommentTextTool.TRANSLATE && Desktop.isDesktopSupported()
actual fun openCommentTextTool(context: PlatformContext, text: String, tool: CommentTextTool): Boolean =
    tool == CommentTextTool.TRANSLATE && openUrl(context,
        "https://translate.google.com/?sl=auto&tl=zh-CN&text=" + URLEncoder.encode(text, StandardCharsets.UTF_8) + "&op=translate")

@Composable
actual fun WallpaperVideo(path: String, playing: Boolean, modifier: Modifier, onError: (String) -> Unit) {
    val latestError = rememberUpdatedState(onError)
    val scope = rememberCoroutineScope()
    val result = remember(path) { runCatching { FxWallpaper(path) { scope.launch { latestError.value(it) } } } }
    LaunchedEffect(result) { if (result.isFailure) latestError.value("视频运行环境无法初始化，已保留静态画面。") }
    val video = result.getOrNull() ?: return
    DisposableEffect(video) { onDispose { video.close() } }
    SwingPanel(background = Color.Transparent, factory = { video.panel }, modifier = modifier,
        update = { video.setPlaying(playing) })
}
private class FxWallpaper(path: String, private val onError: (String) -> Unit) {
    val panel = JFXPanel()
    private var player: MediaPlayer? = null
    private var closed = false
    private var playing = false
    init {
        initializeJavaFx()
        Platform.runLater {
            if (closed) return@runLater
            runCatching {
                val media = Media(File(path).toURI().toString())
                val next = MediaPlayer(media)
                player = next
                next.isMute = true
                next.volume = 0.0
                next.cycleCount = MediaPlayer.INDEFINITE
                val view = MediaView(next)
                val pane = StackPane(view)
                val clip = javafx.scene.shape.Rectangle()
                clip.widthProperty().bind(pane.widthProperty()); clip.heightProperty().bind(pane.heightProperty())
                pane.clip = clip
                fun fit() {
                    if (media.width <= 0 || media.height <= 0) return
                    val scale = maxOf(pane.width / media.width, pane.height / media.height)
                    view.fitWidth = media.width * scale; view.fitHeight = media.height * scale
                    view.isPreserveRatio = true
                }
                pane.widthProperty().addListener { _, _, _ -> fit() }
                pane.heightProperty().addListener { _, _, _ -> fit() }
                next.setOnReady { fit(); if (playing) next.play() }
                next.setOnError { onError("视频无法播放，已保留静态画面。请换用 MP4（H.264）。") }
                media.setOnError { onError("视频格式无法解码，已保留静态画面。") }
                panel.scene = Scene(pane, javafx.scene.paint.Color.TRANSPARENT)
            }.onFailure { onError("视频无法打开，已保留静态画面。") }
        }
    }
    fun setPlaying(value: Boolean) {
        playing = value
        Platform.runLater { if (!closed) { if (value) player?.play() else player?.pause() } }
    }
    fun close() {
        closed = true
        Platform.runLater { player?.dispose(); player = null; panel.scene = null }
    }
}

@Composable
actual fun NativeWebsiteLogin(
    onBegin: () -> Long, onCancel: (Long) -> Unit, onCredential: (Long, String) -> Unit,
    onLoading: (Boolean) -> Unit, onError: (String) -> Unit, modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val loading = rememberUpdatedState(onLoading)
    val failure = rememberUpdatedState(onError)
    val receipt = remember { WebsiteLoginReceipt(onBegin, onCancel, onCredential) }
    val result = remember { runCatching {
        FxWebsiteSession(receipt,
            onLoading = { owner, value -> scope.launch { if (owner.acceptsResult()) loading.value(value) } },
            onError = { owner, message -> scope.launch {
                receipt.close()
                if (owner.acceptsResult()) failure.value(message)
            } },
            onDocument = { owner -> scope.launch { if (owner.acceptsMessage()) receipt.newDocument() } },
            onDeliver = { owner, token -> scope.launch {
                if (owner.acceptsResult()) receipt.deliverAfterCleanup(token) else receipt.close()
            } },
            onRetired = { scope.launch { receipt.close() } },
            onMessage = { owner, raw, url -> scope.launch {
                if (owner.acceptsMessage()) receipt.receive(raw, url, true)?.let { token ->
                    sessionCleanupAndDeliver(receipt, token)
                }
            } })
    } }
    DisposableEffect(receipt) { onDispose { receipt.close() } }
    LaunchedEffect(result) { if (result.isFailure) {
        receipt.close()
        failure.value("无法初始化安全登录窗口，请重新打开或使用现有凭据导入。")
    } }
    val session = result.getOrNull() ?: return
    DisposableEffect(session) { onDispose { session.close() } }
    SwingPanel(factory = { session.panel }, modifier = modifier)
}
/** Called on the Compose dispatcher, then completes only after the isolated profile is cleared. */
private fun sessionCleanupAndDeliver(receipt: WebsiteLoginReceipt, token: String) {
    (DesktopWebsiteSessions.active as? FxWebsiteSession)?.takeIf { it.receipt === receipt }?.deliver(token)
}

/** JavaFX uses one process CookieHandler; every official login shares this ownership lane. */
internal interface DesktopWebsiteSessionOwner {
    /** Called synchronously on the JavaFX thread before another owner takes its cookies. */
    fun closeForReplacement(): Boolean
}

internal object DesktopWebsiteSessions {
    @Volatile var active: DesktopWebsiteSessionOwner? = null
        private set
    @Volatile var generation: Long = 0L
        private set

    fun claim(owner: DesktopWebsiteSessionOwner): Long {
        check(Platform.isFxApplicationThread())
        generation++
        check(active?.closeForReplacement() != false && active == null) { "临时登录会话尚未关闭。" }
        active = owner
        return generation
    }

    fun release(owner: DesktopWebsiteSessionOwner) {
        check(Platform.isFxApplicationThread())
        if (active === owner) active = null
    }

    fun isCurrent(ticket: Long): Boolean = ticket > 0L && ticket == generation
}

/** OpenJFX retains an empty .lock until WebEngine disposal; Windows cannot unlink that handle. */
internal fun clearDesktopWebsiteProfile(profile: File): Boolean = runCatching {
    val root = profile.toPath()
    if (!Files.exists(root)) return@runCatching true
    val lock = root.resolve(".lock")
    var cleared = true
    Files.walk(root).use { paths ->
        paths.sorted(Comparator.reverseOrder()).forEach { path ->
            try { Files.deleteIfExists(path) }
            catch (_: Exception) {
                // No storage/cache file is exempt. Only the empty engine lock and its
                // root directory may remain after all actual page data was removed.
                if (path != root && (path != lock || Files.isSymbolicLink(path) ||
                        !Files.isRegularFile(path) || Files.size(path) != 0L)) cleared = false
            }
        }
    }
    cleared && (!Files.exists(root) || Files.list(root).use { paths ->
        paths.allMatch { it == lock && !Files.isSymbolicLink(it) && Files.isRegularFile(it) && Files.size(it) == 0L }
    })
}.getOrDefault(false)

/** A public JVM class is necessary for JavaFX's documented JSObject.setMember bridge. */
class DesktopAccountBridge(private val receiver: (String) -> Unit) {
    fun postMessage(value: String) { receiver(value) }
}
private class FxWebsiteSession(
    val receipt: WebsiteLoginReceipt,
    private val onLoading: (FxWebsiteSession, Boolean) -> Unit,
    private val onError: (FxWebsiteSession, String) -> Unit,
    private val onDocument: (FxWebsiteSession) -> Unit,
    private val onDeliver: (FxWebsiteSession, String) -> Unit,
    private val onRetired: () -> Unit,
    private val onMessage: (FxWebsiteSession, String, String) -> Unit,
) : DesktopWebsiteSessionOwner {
    val panel = JFXPanel()
    private val profile = Files.createTempDirectory("mangaflow-login-").toFile()
    private val cookies = CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)
    private var previousCookies: CookieHandler? = null
    private var view: WebView? = null
    private var bridge: DesktopAccountBridge? = null
    @Volatile private var closed = false
    @Volatile private var cancelled = false
    @Volatile private var ownership = 0L
    private var cleanupSucceeded = true
    private var credentialPending = false
    init {
        initializeJavaFx()
        Platform.runLater {
            if (closed || cancelled) return@runLater
            runCatching {
                ownership = DesktopWebsiteSessions.claim(this)
                previousCookies = CookieHandler.getDefault()
                CookieHandler.setDefault(cookies)
                onLoading(this, true)
                val browser = WebView()
                view = browser
                val engine = browser.engine
                engine.userDataDirectory = profile
                engine.isJavaScriptEnabled = true
                engine.setCreatePopupHandler { null }
                engine.setOnAlert { event ->
                    if (!closed && allowedWebsitePage(engine.location)) {
                        event.data?.trim()?.take(4096)?.takeIf { it.isNotEmpty() }?.let(PlatformNotices::show)
                    }
                }
                engine.locationProperty().addListener { _, _, url ->
                    if (!closed && !url.isNullOrBlank() && url != "about:blank" && !allowedWebsitePage(url)) {
                        engine.loadWorker.cancel()
                        fail("登录页跳转到了未允许的地址，已停止登录。")
                    }
                }
                engine.loadWorker.stateProperty().addListener(ChangeListener { _, _, state ->
                    if (closed) return@ChangeListener
                    when (state) {
                        Worker.State.SCHEDULED -> onLoading(this, true)
                        Worker.State.SUCCEEDED -> {
                            if (!allowedWebsitePage(engine.location)) return@ChangeListener
                            if (!isWebsiteLoginPage(engine.location)) { onLoading(this, false); return@ChangeListener }
                            onDocument(this)
                            runCatching {
                                val window = engine.executeScript("window") as JSObject
                                bridge = DesktopAccountBridge { raw -> onMessage(this, raw, engine.location) }
                                window.setMember("MangaFlowAccount", bridge)
                                engine.executeScript(websiteObserver(receipt.nonce, "window.MangaFlowAccount"))
                                onLoading(this, false)
                            }.onFailure { fail("无法建立安全登录会话，请重新打开登录。") }
                        }
                        Worker.State.FAILED -> fail("官网登录页未能加载，请检查网络后重试。")
                        else -> Unit
                    }
                })
                panel.scene = Scene(StackPane(browser))
                engine.load(CopyWebsiteEndpoints.LOGIN_PAGE)
            }.onFailure {
                if (ownership == 0L) ownership = DesktopWebsiteSessions.generation
                fail("无法打开官网登录页，请重新打开登录。")
            }
        }
    }
    private fun cleanup(): Boolean {
        if (closed) return cleanupSucceeded
        closed = true
        val engine = view?.engine
        fun clean(block: () -> Unit) { try { block() } catch (_: Exception) { cleanupSucceeded = false } }
        clean { engine?.loadWorker?.cancel() }
        runCatching { engine?.executeScript("window.MangaFlowAccount = undefined; window.localStorage.clear(); window.sessionStorage.clear();") }
        clean { engine?.load(null) }
        clean { panel.scene = null }
        view = null
        bridge = null
        clean { cookies.cookieStore.removeAll() }
        clean {
            if (DesktopWebsiteSessions.active === this && CookieHandler.getDefault() === cookies)
                CookieHandler.setDefault(previousCookies)
        }
        DesktopWebsiteSessions.release(this)
        if (!clearDesktopWebsiteProfile(profile)) cleanupSucceeded = false
        return cleanupSucceeded
    }
    fun acceptsResult(): Boolean = !cancelled && DesktopWebsiteSessions.isCurrent(ownership)
    fun acceptsMessage(): Boolean = acceptsResult() && !closed && DesktopWebsiteSessions.active === this
    fun deliver(token: String) {
        if (!acceptsMessage() || credentialPending) return
        credentialPending = true
        Platform.runLater {
            if (!acceptsMessage()) { credentialPending = false; return@runLater }
            val clean = cleanup()
            credentialPending = false
            if (clean) {
                // Coroutine callbacks return to Compose, through the same receipt owner.
                onLoading(this, false)
                onDeliver(this, token)
            } else onError(this, "临时登录数据清理未完成，账号尚未保存，请重新打开登录。")
        }
    }
    private fun fail(message: String) {
        if (closed || cancelled) return
        cleanup()
        onLoading(this, false)
        onError(this, message)
    }
    fun close() {
        cancelled = true
        Platform.runLater { cleanup() }
    }
    override fun closeForReplacement(): Boolean {
        cancelled = true
        onRetired()
        return cleanup()
    }
}
