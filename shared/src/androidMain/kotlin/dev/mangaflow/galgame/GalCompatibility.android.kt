package dev.mangaflow.galgame

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest

private data class GalWindowsDevice(
    val graphics: GalHostGraphics, val winlator: AndroidGalInstalledRuntime?, val hitode: String?,
    val hitodeLauncher: Boolean, val problem: String?,
)

@Composable
internal actual fun GalCompatibilityInfo(game: GalGame) {
    key(game.id, game.folderUri, game.executable, game.androidPackageName, game.androidSigningKey, game.androidVersionCode) {
        GalCompatibilityContent(game)
        GalRuntimeEvidence(game)
    }
}

@Composable
private fun GalCompatibilityContent(game: GalGame) {
    val context = LocalMangaContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val packageName = galAndroidPackageName(game.androidPackageName)
    if (packageName != null) {
        var summary by remember(game.id, packageName, game.androidSigningKey, game.androidVersionCode) { mutableStateOf<String?>(null) }
        LaunchedEffect(context, game.id, packageName, game.androidSigningKey, game.androidVersionCode, lifecycle) {
            if (!lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
            summary = withContext(Dispatchers.IO) {
                val installed = context.packageManager.galInstalledPackage(packageName)
                val ready = isGalAppShortcutInstalled(context, packageName, game.androidSigningKey, game.androidVersionCode)
                val message = when {
                    installed == null -> "本机尚未查到此应用"
                    game.androidSigningKey == null -> "请重新关联，以核验安装签名"
                    game.androidSigningKey != installed.galSigningKey() -> "已安装的同名应用签名不同"
                    ready -> "已核验本机版本 ${installed.versionName ?: installed.galVersionCode()}（${installed.galVersionCode()}）"
                    game.androidVersionCode?.let { installed.galVersionCode() < it } == true -> "本机版本低于入库版本 ${game.androidVersionCode}"
                    else -> "已安装，缺少可启动的活动"
                }
                val receipt = game.androidSigningKey?.let { galAndroidInstallReceipt(context, packageName, it, game.androidVersionCode) }
                listOfNotNull(packageName, message, receipt).joinToString("\n")
            }
        }
        summary?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        return
    }
    val path = game.executable ?: return
    val folder = game.folderUri ?: return
    if (game.pspDocumentUri != null || !folder.startsWith("content://com.android.externalstorage.documents/tree/")) return
    val arch = game.androidEdition?.windowsExecutables?.get(path)
    if (arch == null && game.runner != GalRunner.WINLATOR) return
    var expanded by remember(game.id, folder, path) { mutableStateOf(false) }
    MotionTextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起 Windows 兼容记录" else "Windows 兼容记录") }
    if (!expanded) return
    var device by remember(game.id, folder, path) { mutableStateOf<GalWindowsDevice?>(null) }
    LaunchedEffect(context, game.id, folder, path, arch, lifecycle) {
        if (!lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        device = withContext(Dispatchers.IO) {
            val info = context.packageManager.galInstalledPackage(galHitodePackage)
            GalWindowsDevice(galHostGraphics(context), androidGalInstalledRuntime(context, GalRunner.WINLATOR),
                info?.versionName ?: info?.galVersionCode()?.toString(), findGalAppIntent(context, galHitodePackage) != null,
                validateGalWindowsLaunch(context, game, GalRunner.WINLATOR))
        }
    }
    val info = device ?: return
    var fingerprint by remember(game.id, folder, path) { mutableStateOf<String?>(null) }
    var checkingFile by remember(game.id, folder, path) { mutableStateOf(false) }
    LaunchedEffect(context, game.id, folder, path, info.problem, lifecycle) {
        if (!lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        fingerprint = null
        if (info.problem == null) {
            checkingFile = true
            try { fingerprint = galWindowsExeFingerprint(context, game) }
            finally { checkingFile = false }
        }
    }
    val prefs = remember(context) { context.getSharedPreferences("gal_windows_compat_notes", Context.MODE_PRIVATE) }
    val key = remember(game.id, folder, path, arch, info, fingerprint) {
        MessageDigest.getInstance("SHA-256").digest(listOf(game.id, folder, path, arch, fingerprint, Build.FINGERPRINT,
            info.graphics.renderer, info.winlator?.version, info.hitode).joinToString("\u0000").toByteArray())
            .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    }
    var observation by remember(key) { mutableStateOf(prefs.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }) }
    var backend by remember(key) { mutableStateOf(observation?.optString("backend").orEmpty()) }
    var note by remember(key) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val abi = Build.SUPPORTED_ABIS.joinToString()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · $abi", style = MaterialTheme.typography.bodySmall)
        Text("$path · ${arch ?: "架构待重扫"}", style = MaterialTheme.typography.bodySmall)
        Text("GPU  ${info.graphics.renderer ?: "未能读取"}\n系统图形接口  " +
            listOfNotNull(info.graphics.gl, info.graphics.vulkan?.let { "Vulkan $it" }).joinToString(" · ").ifEmpty { "未知" },
            style = MaterialTheme.typography.bodySmall)
        if (info.graphics.renderer?.let { it.contains("Mali", true) || it.contains("Immortalis", true) } == true) {
            Text("已识别为 Arm GPU。可在运行器内核对图形后端，Turnip 适用于 Adreno。", style = MaterialTheme.typography.bodySmall)
        }
        Text("Winlator-CN  " + when {
            info.winlator == null -> "未安装"
            info.winlator.launchAvailable -> "${info.winlator.version ?: "版本未知"} · 支持外部请求"
            else -> "${info.winlator.version ?: "版本未知"} · 无可用外部入口"
        }, style = MaterialTheme.typography.bodySmall)
        info.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (arch == "x86" && "arm64-v8a" in Build.SUPPORTED_ABIS) {
            Text("Hitode  ${info.hitode ?: "未安装"} · 仅 32 位 x86，作品目录由 Hitode 选择", style = MaterialTheme.typography.bodySmall)
            if (info.hitodeLauncher && info.problem == null) MotionTextButton(onClick = {
                scope.launch { note = launchGalHitode(context, game).message }
            }) { Text("打开 Hitode 游戏库") }
        }
        if (fingerprint == null) {
            Text(if (checkingFile) "正在核对启动文件…" else "启动文件尚未核验，无法关联本次实测。",
                style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        OutlinedTextField(backend, { backend = it.take(100) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("实测运行器与图形后端") }, placeholder = { Text("从运行器设置读取；未知可留空") })
        fun save(outcome: String) {
            val record = JSONObject().put("result", outcome).put("backend", backend.trim()).put("abi", abi)
                .put("exeSha256", fingerprint).put("android", Build.VERSION.RELEASE).put("sdk", Build.VERSION.SDK_INT)
                .put("model", Build.MODEL).put("gpu", info.graphics.renderer).put("gl", info.graphics.gl)
                .put("vulkan", info.graphics.vulkan).put("exe", path).put("arch", arch)
                .put("winlator", info.winlator?.version).put("hitode", info.hitode).put("at", System.currentTimeMillis())
            prefs.edit().putString(key, record.toString()).apply()
            observation = record
            note = null
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = { save("进入游戏") }) { Text("记录能进入游戏") }
            MotionTextButton(onClick = { save("未能进入") }) { Text("记录未能进入") }
        }
        observation?.let { Text("手动记录 · ${it.optString("result")} · ${it.optString("backend").ifBlank { "后端未记录" }}",
            style = MaterialTheme.typography.bodySmall) }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
