package dev.mangaflow.galgame

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*

/** Runs in Kayo, never in the network-free game package. Installation uses Android's package UI. */
class GalNativeInstallActivity : Activity() {
    private lateinit var core: GalNativeCore
    private lateinit var status: TextView
    private lateinit var action: Button
    private lateinit var meter: ProgressBar
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var task: Job? = null
    private fun dp(n: Int) = (resources.displayMetrics.density * n).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        core = GalNativeCore.entries.firstOrNull { it.slug == intent.getStringExtra("core") } ?: run { finish(); return }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(32), dp(16), dp(32), dp(16))
            addView(TextView(context).apply { text = core.runner.title; textSize = 24f })
            status = TextView(context).apply { setPadding(0, dp(10), 0, dp(6)) }
            addView(status)
            meter = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
            addView(meter)
            action = Button(context)
            addView(action)
            addView(Button(context).apply { text = "返回"; setOnClickListener { finish() } })
        })
    }
    override fun onResume() {
        super.onResume()
        if (!::core.isInitialized || task?.isActive == true) return
        meter.visibility = android.view.View.GONE
        action.isEnabled = core.deviceIssue() == null
        if (core.deviceIssue() == null && hasGalNativeCore(this, core)) {
            status.text = if (core.requires16kBuild()) "已核验官方签名和 16 KiB ARM64 核心。" else "已安装官方 ARM64 组件。"
            action.text = if (intent.data != null) "开始游戏" else "完成"
            action.setOnClickListener {
                intent.data?.let { startActivity(Intent("dev.mangaflow.gal.PLAY").setComponent(core.activity).setData(it)) }
                finish()
            }
        } else {
            status.text = core.deviceIssue() ?: if (core.requires16kBuild())
                "本机需要 16 KiB 版本。下载后将核验组件签名与实际 ARM64 库的内存页对齐，再由 Android 安装。"
                else "从 Kayo 官方发布下载。Android 将核对安装权限，游戏进程只接收所选作品的文件。"
            action.text = if (core.requires16kBuild()) "获取 16 KiB 组件" else "下载并安装"
            action.setOnClickListener { acquire() }
        }
    }
    private fun acquire() {
        if (task?.isActive == true) return
        task = scope.launch {
            action.isEnabled = false
            meter.visibility = android.view.View.VISIBLE
            meter.isIndeterminate = true
            status.text = "正在下载组件"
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
                                                if (total > 0) {
                                                    meter.isIndeterminate = false
                                                    meter.progress = (size * 1000 / total).toInt()
                                                }
                                                status.text = "已下载 ${size / 1048576} MB"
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
                status.text = "等待 Android 安装结果。"
                startActivity(install)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { status.text = e.localizedMessage ?: "下载或安装失败，请重试。" }
            finally { action.isEnabled = true; meter.visibility = android.view.View.GONE }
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
