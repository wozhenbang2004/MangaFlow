package dev.mangaflow.galgame

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import dev.mangaflow.ui.MangaFlowTheme
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*

private class GalInstallIssue(val reason: String) : Exception()

/** Runs in Kayo, never in the network-free game package. Installation uses Android's package UI. */
class GalNativeInstallActivity : ComponentActivity() {
    private lateinit var core: GalNativeCore
    private var status by mutableStateOf<String?>(null)
    private var progress by mutableStateOf<Float?>(null)
    private var busy by mutableStateOf(false)
    private var ready by mutableStateOf<Boolean?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var task: Job? = null
    private var verification: Job? = null
    private var foreground: Any? = null
    private var waitingInstall by mutableStateOf(false)
    private var expired by mutableStateOf(false)
    private var checkFailed by mutableStateOf(false)

    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        core = GalNativeCore.entries.firstOrNull { it.slug == intent.getStringExtra("core") } ?: run { finish(); return }
        val title = intent.getStringExtra("gameTitle")
        val deviceIssue = core.deviceIssue()
        enableEdgeToEdge()
        setContent {
            CompositionLocalProvider(LocalMangaContext provides this@GalNativeInstallActivity) {
                MangaFlowTheme {
                    val colors = MaterialTheme.colorScheme
                    Box(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().padding(24.dp),
                        contentAlignment = Alignment.Center) {
                        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(title ?: "游戏运行组件", style = MaterialTheme.typography.headlineMedium, color = colors.onBackground)
                            Text(core.runner.title.removePrefix("Kayo · ") + if (core.requires16kBuild()) " · 16 KiB" else "",
                                style = MaterialTheme.typography.titleMedium, color = colors.onBackground)
                            Text(deviceIssue ?: when {
                                expired -> "原启动请求已失效，请返回作品页重新选择版本。"
                                checkFailed -> "暂时无法核对组件，请重试检查。"
                                ready == null -> "正在检查本机组件…"
                                ready == true && intent.data == null -> "已安装当前设备适用的组件。"
                                ready == true -> "组件已安装，可以开始游戏。"
                                status != null -> status.orEmpty()
                                else -> "从漫流的官方发布下载组件，随后由 Android 确认安装。"
                            }, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            if (busy) {
                                val fraction = progress
                                if (fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MotionTextButton(onClick = { task?.cancel(); finish() }) { Text(if (busy) "取消下载" else "返回") }
                                val available = ready
                                if (checkFailed) {
                                    MotionButton(onClick = { if (checkFailed && !isFinishing) verify(start = false) }) { Text("重试检查") }
                                } else if (!expired) key(available, busy) {
                                    MotionButton(enabled = !busy && available != null && deviceIssue == null, onClick = {
                                        if (!busy && !expired && ready == available && !isFinishing && foreground != null) {
                                            if (available == true) verify(start = true) else if (available == false) acquire()
                                        }
                                    }) {
                                        Text(when {
                                            busy -> "正在准备"
                                            available == null -> "检查中"
                                            available == true -> if (intent.data == null) "完成" else "开始游戏"
                                            waitingInstall -> "继续安装"
                                            else -> "下载并安装"
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        foreground = Any()
        if (!::core.isInitialized || task?.isActive == true) return
        verify(start = false)
    }

    override fun onPause() {
        foreground = null
        verification?.cancel()
        super.onPause()
    }

    private fun validOffer(uri: Uri?) = uri == null ||
        uri.scheme == "content" && uri.authority == "$packageName.gal.native" && uri.pathSegments.size == 1 &&
            GalNativeProvider.pendingOffer(applicationContext, core, uri.lastPathSegment.orEmpty())

    private fun verify(start: Boolean) {
        val owner = foreground ?: return
        val uri = intent.data
        verification?.cancel()
        checkFailed = false
        ready = null
        verification = scope.launch {
            val (valid, installed) = try {
                withContext(Dispatchers.IO) {
                    val installed = core.deviceIssue() == null && hasGalNativeCore(applicationContext, core)
                    val current = validOffer(uri)
                    current to (current && installed)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (foreground === owner) checkFailed = true
                return@launch
            }
            if (foreground !== owner || isFinishing || isDestroyed) return@launch
            expired = !valid
            ready = installed
            if (start && installed) startReadyGame()
        }
    }

    private fun startReadyGame() {
        try {
            intent.data?.let { startActivity(Intent("dev.mangaflow.gal.PLAY").setComponent(core.activity).setData(it)) }
            finish()
        } catch (_: android.content.ActivityNotFoundException) {
            ready = false
            status = "组件已移除或停用，请重新安装。"
        } catch (_: SecurityException) {
            ready = false
            status = "组件无法接收启动请求，请核对已安装的官方版本。"
        }
    }

    private fun acquire() {
        val owner = foreground ?: return
        if (task?.isActive == true || isFinishing || isDestroyed) return
        val offer = intent.data
        task = scope.launch {
            busy = true
            waitingInstall = false
            progress = null
            status = "正在下载组件…"
            try {
                val file = withContext(Dispatchers.IO) {
                    val directory = File(cacheDir, "updates").apply { mkdirs() }
                    val ready = File(directory, core.asset)
                    if (checked(ready)) return@withContext ready
                    val stage = File.createTempFile("gal-", ".apk", directory)
                    try {
                        val release = "https://github.com/wozhenbang2004/MangaFlow/releases/download/${core.releaseTag}/" + core.asset
                        val connection = connect(release)
                        try {
                            val total = connection.contentLengthLong
                            require(total <= (256L shl 20))
                            connection.inputStream.use { input ->
                                stage.outputStream().use { out ->
                                    val buffer = ByteArray(128 * 1024)
                                    var size = 0L
                                    var reported = 0L
                                    while (true) {
                                        ensureActive()
                                        val n = input.read(buffer)
                                        if (n < 0) break
                                        size += n
                                        require(size <= (256L shl 20))
                                        out.write(buffer, 0, n)
                                        if (size - reported >= 1024 * 1024) {
                                            reported = size
                                            withContext(Dispatchers.Main.immediate) {
                                                progress = total.takeIf { it > 0 }?.let { (size.toDouble() / it).toFloat().coerceIn(0f, 1f) }
                                                status = "已下载 ${size / 1048576} MB" +
                                                    total.takeIf { it > 0 }?.let { " / ${it / 1048576} MB" }.orEmpty()
                                            }
                                        }
                                    }
                                    require(size > 0 && (total < 0 || size == total))
                                    out.fd.sync()
                                }
                            }
                        } finally { connection.disconnect() }
                        require(checked(stage)) { "组件的版本、签名或原生库与本机不匹配。" }
                        android.system.Os.rename(stage.path, ready.path)
                        ready
                    } finally { stage.delete() }
                }
                if (!withContext(Dispatchers.IO) { validOffer(offer) }) {
                    expired = true
                    return@launch
                }
                if (isFinishing || isDestroyed) return@launch
                if (foreground !== owner) {
                    waitingInstall = true
                    status = "组件已下载。请在前台继续安装。"
                    return@launch
                }
                val uri = FileProvider.getUriForFile(this@GalNativeInstallActivity, "$packageName.updates", file)
                val install = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                install.clipData = ClipData.newRawUri("Kayo", uri)
                status = "下载和校验完成。请在 Android 的安装确认中继续。"
                startActivity(install)
            } catch (e: CancellationException) { throw e }
            catch (e: GalInstallIssue) { status = e.reason }
            catch (e: Exception) { status = e.galRuntimeMessage("下载或安装失败，请核对网络和可用空间后重试。") }
            finally {
                busy = false
                if (foreground != null && foreground !== owner && !isFinishing && !isDestroyed) verify(start = false)
            }
        }
    }
    private fun checked(file: File): Boolean = file.isFile && isKayoGalCore(this,
        packageManager.getPackageArchiveInfo(file.path, nativeSigningFlags), core, file)

    private fun connect(initial: String): HttpsURLConnection {
        var url = URL(initial)
        repeat(6) {
            require(url.protocol == "https" && url.userInfo == null && url.port in setOf(-1, 443) &&
                url.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"))
            val conn = (url.openConnection() as HttpsURLConnection).apply {
                instanceFollowRedirects = false; connectTimeout = 15000; readTimeout = 30000
            }
            val code = conn.responseCode
            if (code == 200) return conn
            val redirect = conn.getHeaderField("Location")
            conn.disconnect()
            if (code == 404 && core.requires16kBuild())
                throw GalInstallIssue("官方发布暂未提供 16 KiB 组件。可以返回作品页使用该发行版支持的其他运行方式。")
            if (code !in setOf(301, 302, 303, 307, 308) || redirect == null)
                throw GalInstallIssue("官方发布未能提供组件（HTTP $code）。")
            url = URL(url, redirect)
        }
        throw GalInstallIssue("组件下载重定向次数过多。")
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

@androidx.compose.runtime.Composable
internal fun GalNativeCoreManagement(context: dev.mangaflow.platform.PlatformContext, runner: GalRunner,
    game: GalGame?, library: GalGameLibrary, onNotice: (String) -> Unit) {
    val core = GalNativeCore.entries.firstOrNull { it.runner == runner } ?: return
    dev.mangaflow.ui.motion.MotionTextButton(onClick = {
        try {
            val intent = Intent(context, GalNativeInstallActivity::class.java).putExtra("core", core.slug)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) { onNotice("无法打开组件管理。") }
    }) {
        androidx.compose.material3.Text("管理 " + core.runner.title)
    }
    if (game != null) GalNativeSnapshotControls(context, game, core, library, onNotice)
}
