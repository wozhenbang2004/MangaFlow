package dev.mangaflow.galgame

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX = "android-gal-runtime/"
private const val ENGINEHOST_CAPABILITIES = "dev.enginehost.capabilities"

private data class AndroidGalRuntime(
    val runner: GalRunner,
    val name: String,
    val description: String,
    val version: String,
    val sizeMiB: Int,
    val supportedAbis: Set<String>,
    val download: GalDirectDownload,
)

private val androidGalRuntimes = listOf(
    AndroidGalRuntime(
        GalRunner.ENGINEHOST, "Enginehost",
        "吉里吉里、Ren’Py、ONS 等作品使用的核心。所需核心由 Enginehost 按作品配置。",
        "0.1.5-dev.702", 25, setOf("arm64-v8a", "x86_64"),
        GalDirectDownload(
            "Enginehost",
            "https://github.com/mytop-project/enginehost/releases/download/v0.1.5-dev.702/enginehost-latest.apk",
            "Enginehost-0.1.5-dev.702.apk", GalDownloadPlatform.ANDROID,
            "eb43b003d47af0b10bd9bf59de7da84827998e304372ba15e5e0702c07f69757",
            "${ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX}enginehost/0.1.5-dev.702",
        ),
    ),
    AndroidGalRuntime(
        GalRunner.WINLATOR, "Winlator-CN",
        "运行 Windows 游戏。首次使用需要在 Winlator-CN 内创建容器。",
        "0.4.11.2", 205, setOf("arm64-v8a"),
        GalDirectDownload(
            "Winlator-CN",
            "https://github.com/hostei33/winlator-cn/releases/download/v0.4.11.2/WinlatorCN-261005-2.0.4.11.2.apk",
            "Winlator-CN-0.4.11.2.apk", GalDownloadPlatform.ANDROID,
            "632aaca1eae204a828b66f4a3ab21f3e6b284746c1d0f8701950fd7f480ef70b",
            "${ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX}winlator-cn/0.4.11.2",
        ),
    ),
    AndroidGalRuntime(
        GalRunner.STEAM, "GameNative",
        "用于启动库中以前关联的 Steam 游戏。",
        "1.4.1", 549, setOf("arm64-v8a"),
        GalDirectDownload(
            "GameNative",
            "https://github.com/utkarshdalal/GameNative/releases/download/v1.4.1/gamenative-v1.4.1.apk",
            "GameNative-1.4.1.apk", GalDownloadPlatform.ANDROID,
            "4bd5ea979a38afd65a2eb076793b3d3435ecbeb301006d7d91580d7334dccad6",
            "${ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX}gamenative/1.4.1",
        ),
    ),
)

private data class AndroidGalRuntimeSnapshot(
    val install: AndroidGalInstalledRuntime?,
    val coreLabels: List<String>?,
)

@Composable
internal actual fun GalRuntimeManagement(
    context: PlatformContext,
    game: GalGame?,
    runner: GalRunner?,
    downloads: GalDownloadCenter,
    onNotice: (String) -> Unit,
) {
    // The old Steam route remains available only from its existing game entry.
    val runtimes = remember(runner) {
        androidGalRuntimes.filter { runtime ->
            if (runner == null) runtime.runner != GalRunner.STEAM else runtime.runner == runner
        }
    }
    val showWebCore = runner == null || runner == GalRunner.KIRIKIRI_WEB
    val showPspRunner = runner == null
    if (!showWebCore && !showPspRunner && runtimes.isEmpty()) return

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var snapshots by remember(context, runtimes) {
        mutableStateOf<Map<GalRunner, AndroidGalRuntimeSnapshot>>(emptyMap())
    }
    var webCoreInstalled by remember(context) { mutableStateOf<Boolean?>(null) }
    var pspRunnerInstalled by remember(context) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(context, lifecycle, runtimes, showWebCore, showPspRunner) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshots = emptyMap()
            if (showWebCore) {
                webCoreInstalled = withContext(Dispatchers.IO) { isGalgameWebCoreInstalled(context) }
            }
            if (showPspRunner) {
                pspRunnerInstalled = withContext(Dispatchers.IO) { galPspRunnerIntent(context) != null }
            }
            snapshots = withContext(Dispatchers.IO) {
                runtimes.associate { runtime ->
                    val installed = androidGalInstalledRuntime(context, runtime.runner)
                    val cores = if (installed != null && runtime.runner == GalRunner.ENGINEHOST) {
                        readEnginehostCores(context)
                    } else null
                    runtime.runner to AndroidGalRuntimeSnapshot(installed, cores)
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showWebCore) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("吉里吉里网页核心", style = MaterialTheme.typography.titleMedium)
                Text("按需下载，支持的作品可直接在 Kayo 内打开。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                MotionButton(
                    enabled = webCoreInstalled != null,
                    onClick = {
                        if (!openGalgameWebSetup(context)) onNotice("无法打开吉里吉里核心管理。")
                    },
                ) {
                    Text(when (webCoreInstalled) {
                        true -> "打开核心管理"
                        false -> "准备吉里吉里核心"
                        null -> "正在检查核心…"
                    })
                }
            }
        }
        runtimes.forEachIndexed { index, runtime ->
            if (showWebCore || index > 0) HorizontalDivider()
            GalRuntimeRow(context, game, runtime, snapshots[runtime.runner], downloads, onNotice)
        }
        if (showPspRunner) {
            HorizontalDivider()
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("PPSSPP", style = MaterialTheme.typography.titleMedium)
                Text("使用你选择的 PSP 游戏文件。首次使用请完成 PPSSPP 的初始设置。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                MotionButton(enabled = pspRunnerInstalled != null, onClick = {
                    val opened = if (pspRunnerInstalled == true) {
                        galPspRunnerIntent(context)?.let { startRunner(context, it) } == true
                    } else {
                        GalRunner.PPSSPP.releasePage?.let { openPlatformUrl(context, it) } == true
                    }
                    if (!opened) onNotice("无法打开 PPSSPP。")
                }) {
                    Text(when (pspRunnerInstalled) {
                        true -> "打开 PPSSPP"
                        false -> "从官网下载"
                        null -> "正在检查 PPSSPP…"
                    })
                }
            }
        }
    }
}

@Composable
private fun GalRuntimeRow(
    context: PlatformContext,
    game: GalGame?,
    runtime: AndroidGalRuntime,
    snapshot: AndroidGalRuntimeSnapshot?,
    downloads: GalDownloadCenter,
    onNotice: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val asset = runtime.download
    val installed = snapshot?.install
    val transfer = downloads.states[asset.key]
    val compatibleAbi = Build.SUPPORTED_ABIS.any { it in runtime.supportedAbis }
    var verifying by remember(asset.key) { mutableStateOf(false) }
    var preparingCore by remember(asset.key, game?.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(runtime.name, style = MaterialTheme.typography.titleMedium)
        Text(runtime.description, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            when {
                snapshot == null -> "正在检查安装状态…"
                installed == null && !compatibleAbi -> "此发布包不支持当前设备架构"
                installed == null -> "未安装 · ${runtime.version} · 约 ${runtime.sizeMiB} MB"
                installed.launchAvailable -> "已安装" + installed.version?.let { " · $it" }.orEmpty()
                else -> "已安装，但此版本没有可用的外部启动入口"
            },
            style = MaterialTheme.typography.bodySmall,
        )

        if (runtime.runner == GalRunner.ENGINEHOST && installed != null) {
            val cores = snapshot?.coreLabels
            Text(
                when {
                    cores == null -> "无法读取已安装核心。可在 Enginehost 中查看。"
                    cores.isEmpty() -> "还未安装核心"
                    else -> "已安装核心 · ${cores.joinToString("、")}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (installed?.launchAvailable == true) {
            val selectedGameHasFolder = game?.folderUri != null
            if (runtime.runner == GalRunner.ENGINEHOST && game != null && selectedGameHasFolder &&
                resolveGalRunner(game) == GalRunner.ENGINEHOST
            ) {
                MotionButton(enabled = !preparingCore, onClick = {
                    if (preparingCore) return@MotionButton
                    preparingCore = true
                    scope.launch {
                        try {
                            onNotice(prepareAndroidGalEngineCore(context, game).message)
                        } finally {
                            preparingCore = false
                        }
                    }
                }) { Text(if (preparingCore) "正在打开…" else "准备所需核心并启动") }
                MotionTextButton(onClick = {
                    if (!openGalRunnerSetup(context, game, runtime.runner)) onNotice("无法打开 Enginehost。")
                }) { Text("配置这款游戏") }
            }
            MotionTextButton(onClick = {
                if (!openAndroidGalRuntime(context, runtime.runner)) onNotice("无法打开 ${runtime.name}。")
            }) {
                Text(if (runtime.runner == GalRunner.WINLATOR) "管理容器" else "打开 ${runtime.name}")
            }
        } else if (snapshot != null && compatibleAbi) {
            when (transfer?.phase) {
                GalDownloadPhase.PREPARING -> Unit
                GalDownloadPhase.WAITING, GalDownloadPhase.TRANSFERRING -> {
                    val current = requireNotNull(transfer)
                    val received = current.received
                    val total = current.total?.takeIf { it > 0 }
                    if (total == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(
                        progress = { (received.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        if (current.phase == GalDownloadPhase.WAITING) "等待下载"
                        else "已下载 ${received / 1_048_576} MB" + total?.let { " / ${it / 1_048_576} MB" }.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    MotionTextButton(onClick = { downloads.cancel(asset.key) }) { Text("取消下载") }
                }
                GalDownloadPhase.READY -> transfer?.file?.let { file ->
                    MotionButton(enabled = !verifying, onClick = {
                        if (verifying) return@MotionButton
                        if (!context.packageManager.canRequestPackageInstalls()) {
                            val opened = openInstallSourceSettings(context)
                            onNotice(if (opened) "允许此来源安装应用后，返回点「安装运行器」。"
                                else "系统暂时不允许从此来源安装应用。")
                            return@MotionButton
                        }
                        verifying = true
                        scope.launch {
                            try {
                                if (!verifyAndroidGalRuntimeApk(context, file, requireNotNull(asset.sha256))) {
                                    downloads.forget(asset.key)
                                    onNotice("安装包已失效或校验失败，请重新下载。")
                                } else if (!openAndroidGalRuntimeInstaller(context, file)) {
                                    onNotice("无法打开系统安装器。")
                                }
                            } finally {
                                verifying = false
                            }
                        }
                    }) { Text(if (verifying) "正在校验安装包…" else "安装运行器") }
                }
                GalDownloadPhase.FAILED, null -> {
                    transfer?.message?.let { Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall) }
                    MotionButton(onClick = { downloads.start(asset) {} }) {
                        Text(if (transfer == null) "下载运行器" else "重新下载")
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun readEnginehostCores(context: PlatformContext): List<String>? {
    return try {
        val provider = context.packageManager.resolveContentProvider(ENGINEHOST_CAPABILITIES, 0) ?: return null
        if (provider.packageName != "dev.enginehost" || !provider.exported) return null
        val uri = Uri.parse("content://$ENGINEHOST_CAPABILITIES/installed")
        context.contentResolver.query(uri, arrayOf("engine", "runtimeVersion"), null, null, null)?.use { cursor ->
            buildList {
                var rows = 0
                while (rows < 48 && cursor.moveToNext()) {
                    rows += 1
                    val id = cursor.getString(0)?.take(32) ?: continue
                    val name = when (id) {
                        "kirikiri2" -> "吉里吉里"
                        "renpy" -> "Ren’Py"
                        "nscripter" -> "ONS"
                        "rpgmaker" -> "RPG Maker"
                        "buriko" -> "BGI"
                        "cmvs" -> "CMVS"
                        else -> id
                    }
                    val version = cursor.getString(1)?.takeIf(String::isNotBlank)?.take(24)
                    val label = name + version?.let { " $it" }.orEmpty()
                    if (label !in this) add(label)
                }
            }
        }
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
}

private fun openInstallSourceSettings(context: PlatformContext): Boolean = try {
    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
