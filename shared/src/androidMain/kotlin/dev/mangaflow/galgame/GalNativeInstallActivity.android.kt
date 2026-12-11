package dev.mangaflow.galgame

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.mangaflow.ui.MangaFlowTheme
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*

/** Runs in Kayo, never in the network-free game package. Installation uses Android's package UI. */
class GalNativeInstallActivity : ComponentActivity() {
    private lateinit var core: GalNativeCore
    private var status by mutableStateOf<String?>(null)
    private var progress by mutableStateOf<Float?>(null)
    private var busy by mutableStateOf(false)
    private var ready by mutableStateOf<Boolean?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var task: Job? = null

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
                                ready == true -> "组件已安装，可以开始游戏。"
                                status != null -> status.orEmpty()
                                ready == null -> "正在检查本机组件…"
                                else -> "从漫流的官方发布下载组件，随后由 Android 确认安装。"
                            }, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            if (busy) {
                                val fraction = progress
                                if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                                else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MotionTextButton(onClick = { finish() }) { Text(if (busy) "取消下载" else "返回") }
                                MotionButton(enabled = !busy && ready != null && deviceIssue == null, onClick = {
                                    if (ready == true) startReadyGame() else acquire()
                                }) {
                                    Text(when {
                                        busy -> "正在准备"
                                        ready == true -> if (intent.data == null) "完成" else "开始游戏"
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

    override fun onResume() {
        super.onResume()
        if (!::core.isInitialized || task?.isActive == true) return
        scope.launch {
            ready = withContext(Dispatchers.IO) { core.deviceIssue() == null && hasGalNativeCore(this@GalNativeInstallActivity, core) }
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
        if (task?.isActive == true) return
        task = scope.launch {
            busy = true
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
                val uri = FileProvider.getUriForFile(this@GalNativeInstallActivity, "$packageName.updates", file)
                val install = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                install.clipData = ClipData.newRawUri("Kayo", uri)
                status = "下载和校验完成。请在 Android 的安装确认中继续。"
                startActivity(install)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { status = e.localizedMessage ?: "下载或安装失败，请重试。" }
            finally { busy = false }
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
                throw java.io.IOException("官方发布暂未提供 16 KiB 组件。可以返回作品页使用该发行版支持的其他运行方式。")
            if (code !in setOf(301, 302, 303, 307, 308) || redirect == null)
                throw java.io.IOException("官方发布未能提供组件（HTTP $code）。")
            url = URL(url, redirect)
        }
        throw java.io.IOException("组件下载重定向次数过多。")
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

@androidx.compose.runtime.Composable
internal fun GalNativeCoreManagement(context: dev.mangaflow.platform.PlatformContext, runner: GalRunner,
    game: GalGame?, onNotice: (String) -> Unit) {
    val core = GalNativeCore.entries.firstOrNull { it.runner == runner } ?: return
    dev.mangaflow.ui.motion.MotionTextButton(onClick = {
        try {
            val intent = Intent(context, GalNativeInstallActivity::class.java).putExtra("core", core.slug)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) { onNotice(e.localizedMessage ?: "无法打开组件管理。") }
    }) {
        androidx.compose.material3.Text("管理 " + core.runner.title)
    }
    if (game != null) {
        var ask by remember(game.id, core) { mutableStateOf(false) }
        var running by remember(game.id, core) { mutableStateOf(false) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        val state by androidx.compose.runtime.produceState(false to false, game.id, game.folderUri, core, lifecycle) {
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                value = nativeSnapshotState(context, game, core)
                awaitCancellation()
            }
        }
        if (state.first) {
            dev.mangaflow.ui.motion.MotionTextButton(onClick = { ask = true }, enabled = state.second && !running) {
                androidx.compose.material3.Text("恢复切换前原生存档")
            }
        }
        if (ask) androidx.compose.material3.AlertDialog(onDismissRequest = { ask = false },
            title = { androidx.compose.material3.Text("恢复《${game.title}》的存档？") },
            text = { androidx.compose.material3.Text("将恢复 ${core.runner.title} 切换前的快照。当前存档会先另行备份。") },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { ask = false }) { androidx.compose.material3.Text("取消") } },
            confirmButton = { androidx.compose.material3.TextButton(onClick = {
                ask = false
                running = true
                scope.launch {
                    try { restoreNativeSnapshot(context, game, core); onNotice("已恢复切换前原生存档。") } catch (e: CancellationException) { throw e } catch (e: Exception) { onNotice(e.localizedMessage ?: "未能恢复存档。") }
                    finally { running = false }
                }
            }) { androidx.compose.material3.Text("恢复") } })
    }
}
