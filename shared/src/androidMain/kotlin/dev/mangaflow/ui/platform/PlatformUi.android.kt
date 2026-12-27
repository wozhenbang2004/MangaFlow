package dev.mangaflow.ui.platform

import android.app.Activity
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.view.ViewTreeObserver
import android.view.Window
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.MultiWindowModeChangedInfo
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.BitmapImage
import coil3.Image
import coil3.request.ImageRequest
import coil3.request.allowHardware
import dev.mangaflow.account.CopyWebsiteLogin
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.ui.LocalMangaWindow
import java.util.WeakHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
actual fun rememberDocumentPicker(kind: DocumentPickerKind, onResult: (List<String>) -> Unit): DocumentPickerLauncher {
    val latest = rememberUpdatedState(onResult)
    val context = LocalContext.current
    fun choose(action: () -> Unit) {
        try {
            action()
        } catch (_: android.content.ActivityNotFoundException) {
            latest.value(emptyList())
            Toast.makeText(context, "找不到系统文件选择器，请检查文件管理应用是否启用", Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            latest.value(emptyList())
            Toast.makeText(context, "系统拒绝打开文件选择器，请检查访问权限", Toast.LENGTH_LONG).show()
        }
    }
    return when (kind) {
        DocumentPickerKind.OPEN -> {
            val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                latest.value(uri?.let { listOf(it.toString()) }.orEmpty())
            }
            remember(launcher, context) { DocumentPickerLauncher { types, _ ->
                choose { launcher.launch(types.ifEmpty { arrayOf("*/*") }) }
            } }
        }
        DocumentPickerKind.OPEN_MULTIPLE -> {
            val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                latest.value(uris.map(Uri::toString))
            }
            remember(launcher, context) { DocumentPickerLauncher { types, _ ->
                choose { launcher.launch(types.ifEmpty { arrayOf("*/*") }) }
            } }
        }
        DocumentPickerKind.FOLDER -> {
            val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                latest.value(uri?.let { listOf(it.toString()) }.orEmpty())
            }
            remember(launcher, context) { DocumentPickerLauncher { _, _ -> choose { launcher.launch(null) } } }
        }

    }
}

@Composable
actual fun rememberTextDocumentSaver(onResult: (DocumentSaveResult) -> Unit): TextDocumentSaver {
    val context = LocalContext.current
    val latest = rememberUpdatedState(onResult)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pending = remember { arrayOfNulls<String>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = pending[0]
        pending[0] = null
        if (uri == null) latest.value(DocumentSaveResult(false))
        else if (text == null) latest.value(DocumentSaveResult(false, "备份内容已释放，请重新导出。"))
        else scope.launch {
            val result = runCatching { writeDocumentText(context, uri.toString(), text) }
            latest.value(if (result.isSuccess) DocumentSaveResult(true) else DocumentSaveResult(false,
                "备份导出失败，请检查文件权限与可用空间。"))
        }
    }
    return remember(launcher) { TextDocumentSaver { name, text ->
        if (pending[0] != null) latest.value(DocumentSaveResult(false, "请先完成当前导出"))
        else {
            pending[0] = text
            try { launcher.launch(name) }
            catch (_: Exception) {
                pending[0] = null
                latest.value(DocumentSaveResult(false, "无法打开保存窗口，请检查系统文件管理器。"))
            }
        }
    } }
}

actual suspend fun readDocumentText(context: PlatformContext, uri: String, maxBytes: Int): String = withContext(Dispatchers.IO) {
    require(maxBytes in 1..64 * 1024 * 1024)
    val input = context.contentResolver.openInputStream(Uri.parse(uri)) ?: error("无法读取所选文件")
    input.use {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = it.read(buffer)
            if (count < 0) break
            require(output.size() + count <= maxBytes) { "备份文件过大或格式异常" }
            output.write(buffer, 0, count)
        }
        output.toByteArray().decodeToString()
    }
}
actual suspend fun writeDocumentText(context: PlatformContext, uri: String, text: String): Unit = withContext(Dispatchers.IO) {
    val output = context.contentResolver.openOutputStream(Uri.parse(uri), "wt") ?: error("无法创建备份文件")
    output.bufferedWriter().use { it.write(text) }
}
actual fun documentName(context: PlatformContext, uri: String): String {
    val parsed = Uri.parse(uri)
    return runCatching {
        context.contentResolver.query(parsed, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull().orEmpty().ifBlank {
        Uri.decode(parsed.lastPathSegment.orEmpty()).substringAfterLast(':').substringAfterLast('/').ifBlank { "本地漫画" }
    }
}
actual fun releasePickedDocuments(uris: List<String>) = Unit
actual fun copyText(context: PlatformContext, label: String, text: String): Boolean = runCatching {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text)); true
}.getOrDefault(false)
actual fun showPlatformMessage(context: PlatformContext, text: String) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
actual fun notificationsEnabled(context: PlatformContext): Boolean =
    context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true
actual suspend fun queryNotificationsEnabled(context: PlatformContext): Boolean = notificationsEnabled(context)
private fun NotificationManager.updateChannel() =
    getNotificationChannel(dev.mangaflow.update.UpdateManager.CHANNEL)

internal actual suspend fun queryUpdateReminderAccess(context: PlatformContext): UpdateReminderAccess =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val manager = context.getSystemService(NotificationManager::class.java)
        when {
            manager == null -> UpdateReminderAccess.UNAVAILABLE
            Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED -> UpdateReminderAccess.PERMISSION
            !manager.areNotificationsEnabled() -> UpdateReminderAccess.APP_MUTED
            manager.updateChannel()?.importance == NotificationManager.IMPORTANCE_NONE -> UpdateReminderAccess.CHANNEL_MUTED
            else -> UpdateReminderAccess.ENABLED
        }
    }

actual fun openNotificationSettings(context: PlatformContext): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java)
    val channel = manager?.takeIf { it.areNotificationsEnabled() }?.updateChannel()
    if (channel != null && runCatching {
        context.startActivity(Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, channel.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess) return true
    return runCatching {
        context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}
actual fun openUrl(context: PlatformContext, url: String): Boolean = runCatching {
    val parsed = Uri.parse(url)
    require(parsed.scheme == "https" || parsed.scheme == "http")
    context.startActivity(Intent(Intent.ACTION_VIEW, parsed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
}.getOrDefault(false)
actual val modernPlatformBlur: Boolean get() = Build.VERSION.SDK_INT >= 31
actual fun ImageRequest.Builder.softwareBitmap(): ImageRequest.Builder = allowHardware(false)
actual fun imagePixelAt(image: Image, x: Int, y: Int): Int? = runCatching {
    (image as? BitmapImage)?.bitmap?.takeUnless { it.isRecycled }?.getPixel(x, y)
}.getOrNull()

@Composable
internal actual fun AppOrientation(landscape: Boolean, immersiveLandscape: Boolean, awaitViewport: Boolean): Boolean {
    val activity = LocalContext.current.nativeActivity() as? ComponentActivity ?: return true
    val configuration = LocalConfiguration.current
    val orientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    val windowed = attachAndroidLandscapeSystemBars(activity, immersiveLandscape)
    LaunchedEffect(activity, orientation, windowed) {
        // PiP and split-screen share their orientation with the other windows.
        if (!activity.inWindowedMode && activity.requestedOrientation != orientation) {
            activity.requestedOrientation = orientation
        }
    }

    val viewport = LocalMangaWindow.current
    val awaitingOrientation = awaitViewport && !windowed && !activity.inWindowedMode && if (landscape) {
        configuration.orientation != Configuration.ORIENTATION_LANDSCAPE || viewport.width < viewport.height
    } else {
        configuration.orientation != Configuration.ORIENTATION_PORTRAIT || viewport.width > viewport.height
    }
    val ready = remember(activity, orientation, awaitViewport) { mutableStateOf(!awaitingOrientation) }
    LaunchedEffect(activity, orientation, awaitingOrientation) {
        if (!ready.value) {
            // Mount the destination in its intended viewport. Window managers that ignore
            // the orientation request still receive an interactive, measured fallback.
            if (awaitingOrientation) delay(700L)
            ready.value = true
        }
    }
    return ready.value || !awaitingOrientation
}

/** An independent app Activity can share the same per-window policy without requesting rotation. */
@Composable
internal fun AndroidLandscapeSystemBars() {
    val activity = LocalContext.current.nativeActivity() as? ComponentActivity ?: return
    attachAndroidLandscapeSystemBars(activity, immersiveLandscape = true)
}

@Composable
private fun attachAndroidLandscapeSystemBars(activity: ComponentActivity, immersiveLandscape: Boolean): Boolean {
    val orientation = LocalConfiguration.current.orientation
    val windowed = remember(activity) { mutableStateOf(activity.inWindowedMode) }
    val bars = remember(activity) { systemBarsFor(activity.window) }
    DisposableEffect(activity, bars) {
        val decor = activity.window.decorView
        val observer = decor.viewTreeObserver
        fun updateWindowMode(reapply: Boolean = false) {
            windowed.value = activity.inWindowedMode
            bars.reconcile(activity, reapply)
        }
        val multiWindowListener = Consumer<MultiWindowModeChangedInfo> { updateWindowMode() }
        val pipListener = Consumer<PictureInPictureModeChangedInfo> { updateWindowMode() }
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused) updateWindowMode(reapply = true)
        }
        activity.addOnMultiWindowModeChangedListener(multiWindowListener)
        activity.addOnPictureInPictureModeChangedListener(pipListener)
        observer.addOnWindowFocusChangeListener(focusListener)
        updateWindowMode()
        onDispose {
            activity.removeOnMultiWindowModeChangedListener(multiWindowListener)
            activity.removeOnPictureInPictureModeChangedListener(pipListener)
            val currentObserver = if (observer.isAlive) observer else decor.viewTreeObserver
            if (currentObserver.isAlive) currentObserver.removeOnWindowFocusChangeListener(focusListener)
            bars.immersiveRequested = false
            bars.reconcile(activity)
        }
    }
    // Config changes are handled in place. This never participates in orientation readiness.
    SideEffect {
        bars.immersiveRequested = immersiveLandscape
        bars.reconcile(activity, orientation = orientation)
    }
    return windowed.value
}

private val Activity.inWindowedMode: Boolean
    get() = isInMultiWindowMode || isInPictureInPictureMode

private val androidWindowBars = WeakHashMap<Window, AndroidWindowSystemBars>()

private fun systemBarsFor(window: Window): AndroidWindowSystemBars =
    androidWindowBars.getOrPut(window) { AndroidWindowSystemBars() }

private data class AndroidBarVisibility(val status: Boolean, val navigation: Boolean, val behavior: Int) {
    fun applyTo(controller: WindowInsetsControllerCompat) {
        val statusType = WindowInsetsCompat.Type.statusBars()
        val navigationType = WindowInsetsCompat.Type.navigationBars()
        val visible = (if (status) statusType else 0) or (if (navigation) navigationType else 0)
        val hidden = (statusType or navigationType) and visible.inv()
        controller.systemBarsBehavior = behavior
        if (visible != 0) controller.show(visible)
        if (hidden != 0) controller.hide(hidden)
    }
}

internal fun WindowInsetsControllerCompat.hideAndroidLandscapeSystemBars() {
    AndroidBarVisibility(status = false, navigation = false,
        behavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE).applyTo(this)
}

private class AndroidWindowSystemBars {
    var immersiveRequested = false
    val immersive = mutableStateOf(false)
    var reader: Pair<Any, Boolean>? = null
    private var original: AndroidBarVisibility? = null
    private var applied: AndroidBarVisibility? = null

    fun reconcile(
        activity: Activity,
        reapply: Boolean = false,
        orientation: Int = activity.resources.configuration.orientation,
    ) {
        val windowed = activity.inWindowedMode
        val landscape = immersiveRequested && !windowed && orientation == Configuration.ORIENTATION_LANDSCAPE
        immersive.value = landscape
        val controlsVisible = when {
            windowed -> null
            landscape -> false
            else -> reader?.second
        }
        val next = controlsVisible?.let {
            AndroidBarVisibility(it, it, WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE)
        }
        if ((next == applied && !reapply) || (next == null && original == null)) return
        val window = activity.window
        val decor = window.decorView
        val controller = WindowCompat.getInsetsController(window, decor)
        // Keep the pre-app visibility through ownership changes. A reader disposing
        // behind landscape never restores a snapshot over the current root.
        if (next == null) {
            original?.applyTo(controller)
            original = null
        } else {
            if (original == null) {
                val insets = ViewCompat.getRootWindowInsets(decor)
                original = AndroidBarVisibility(
                    status = insets?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: true,
                    navigation = insets?.isVisible(WindowInsetsCompat.Type.navigationBars()) ?: true,
                    behavior = controller.systemBarsBehavior,
                )
            }
            next.applyTo(controller)
        }
        applied = next
    }
}

internal fun setAndroidReaderSystemBars(activity: Activity, owner: Any, controlsVisible: Boolean) {
    val bars = systemBarsFor(activity.window)
    bars.reader = owner to controlsVisible
    bars.reconcile(activity)
}

internal fun releaseAndroidReaderSystemBars(activity: Activity, owner: Any) {
    val bars = systemBarsFor(activity.window)
    if (bars.reader?.first !== owner) return
    bars.reader = null
    bars.reconcile(activity)
}

@Composable
internal fun androidLandscapeImmersiveBars(): Boolean {
    val activity = LocalContext.current.nativeActivity() ?: return false
    val bars = remember(activity) { systemBarsFor(activity.window) }
    return bars.immersive.value
}

@Composable
actual fun SystemBarAppearance(lightStatus: Boolean, lightNavigation: Boolean, active: Boolean) {
    val activity = LocalContext.current.nativeActivity()
    SideEffect {
        if (active && activity != null) WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = lightStatus
            isAppearanceLightNavigationBars = lightNavigation
        }
    }
}
private tailrec fun Context.nativeActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.nativeActivity()
    else -> null
}
@Composable
actual fun NativeWebsiteLogin(
    onBegin: () -> Long, onCancel: (Long) -> Unit, onCredential: (Long, String) -> Unit,
    onLoading: (Boolean) -> Unit, onError: (String) -> Unit, modifier: Modifier,
) {
    val session = remember { CopyWebsiteLogin(onBegin, onCancel, onCredential, onLoading, onError) }
    DisposableEffect(session) { onDispose { session.close() } }
    AndroidView(factory = session::create, modifier = modifier, onReset = null, onRelease = { session.close() })
}
private fun textIntent(text: String, tool: CommentTextTool): Intent? = when (tool) {
    CommentTextTool.TRANSLATE -> if (Build.VERSION.SDK_INT >= 29) Intent(Intent.ACTION_TRANSLATE).putExtra(Intent.EXTRA_TEXT, text) else null
    CommentTextTool.PROCESS_TEXT -> Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
        .putExtra(Intent.EXTRA_PROCESS_TEXT, text).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
}
@Suppress("DEPRECATION")
private fun handler(context: Context, intent: Intent): Boolean = runCatching {
    context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).any {
        val activity = it.activityInfo
        activity != null && activity.exported && activity.enabled && activity.applicationInfo.enabled &&
            (activity.permission.isNullOrEmpty() || context.checkSelfPermission(activity.permission) == PackageManager.PERMISSION_GRANTED)
    }
}.getOrDefault(false)
actual fun availableCommentTextTool(context: PlatformContext, text: String, tool: CommentTextTool): Boolean {
    val base = textIntent(text, tool) ?: return false
    return handler(context, base) || (tool == CommentTextTool.TRANSLATE && handler(context, Intent(base).setType("text/plain")))
}
actual fun openCommentTextTool(context: PlatformContext, text: String, tool: CommentTextTool): Boolean = runCatching {
    val base = textIntent(text, tool) ?: return false
    val target = if (handler(context, base)) base else Intent(base).setType("text/plain").takeIf { handler(context, it) } ?: return false
    context.startActivity(Intent.createChooser(target, if (tool == CommentTextTool.TRANSLATE) "选择翻译应用" else "选择文本工具")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
}.getOrDefault(false)
