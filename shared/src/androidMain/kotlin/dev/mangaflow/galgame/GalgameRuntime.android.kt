package dev.mangaflow.galgame

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.FittedChoiceTabs
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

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
        GalRunner.PPSSPP, "PPSSPP",
        "外部 PSP 模拟器，可启动已添加的本机游戏文件。",
        "1.20.4", 43, setOf("arm64-v8a", "armeabi-v7a", "x86_64"),
        GalDirectDownload(
            "PPSSPP",
            "https://www.ppsspp.org/files/1_20_4/ppsspp.apk",
            "PPSSPP-1.20.4.apk", GalDownloadPlatform.ANDROID,
            "dd702a31270ecd68db37afee311d6efe08b1d4da9601d2750ce1a73bbd316c3f",
            "${ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX}ppsspp/1.20.4",
        ),
    ),
    AndroidGalRuntime(
        GalRunner.ENGINEHOST, "Enginehost",
        "外部 Android 运行器。Enginehost 在自己的应用内安装和管理游戏核心。",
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
        "外部 Android 运行器。在 Winlator-CN 中创建容器后可启动适用的 Windows 游戏。",
        "0.4.11.2", 205, setOf("arm64-v8a"),
        GalDirectDownload(
            "Winlator-CN",
            "https://github.com/hostei33/winlator-cn/releases/download/v0.4.11.2/WinlatorCN-261005-2.0.4.11.2.apk",
            "Winlator-CN-0.4.11.2.apk", GalDownloadPlatform.ANDROID,
            "632aaca1eae204a828b66f4a3ab21f3e6b284746c1d0f8701950fd7f480ef70b",
            "${ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX}winlator-cn/0.4.11.2",
        ),
    ),
)

private data class AndroidGalRuntimeSnapshot(
    val install: AndroidGalInstalledRuntime?,
    val coreLabels: List<String>?,
    val failed: Boolean = false,
)

private suspend fun inspectRuntime(
    context: PlatformContext, runner: GalRunner, engine: GalEngine?,
): AndroidGalRuntimeSnapshot = withContext(Dispatchers.IO) {
    try {
        val installed = if (runner == GalRunner.PPSSPP) installedGalPspRuntime(context)
            else androidGalInstalledRuntime(context, runner)
        val cores = if (installed != null && runner == GalRunner.ENGINEHOST)
            readEnginehostCores(context, engine) else null
        AndroidGalRuntimeSnapshot(installed, cores)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        AndroidGalRuntimeSnapshot(null, null, failed = true)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal actual fun GalRuntimeManagement(
    context: PlatformContext,
    game: GalGame?,
    runner: GalRunner?,
    library: GalGameLibrary,
    onNotice: (String) -> Unit,
    onPlayReady: ((prepareEngineCore: Boolean) -> Unit)?,
) {
    val downloads = library.downloads
    val selectedRunner = game?.let { entry ->
        (runner?.takeUnless { it == GalRunner.AUTO } ?: resolveGalRunner(entry)).takeIf { it in galRunnersForGame(entry) }
    }
    if (game != null && selectedRunner == null) return
    val runtimes = remember(game == null, selectedRunner) {
        androidGalRuntimes.filter { if (game == null) it.runner != GalRunner.WINLATOR else it.runner == selectedRunner }
    }
    val showWebCore = game == null || selectedRunner == GalRunner.KIRIKIRI_WEB
    val native = listOf(GalRunner.KIRIKIRI_NATIVE, GalRunner.ONS_NATIVE).filter { game == null || it == selectedRunner }
    val showRenpy = game == null || selectedRunner == GalRunner.RENPY
    if (!showWebCore && !showRenpy && native.isEmpty() && runtimes.isEmpty()) return

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var snapshots by remember(context, runtimes, game?.id, game?.engine) {
        mutableStateOf<Map<GalRunner, AndroidGalRuntimeSnapshot>>(emptyMap())
    }
    var webCoreInstalled by remember(context, game?.id, game?.folderUri) { mutableStateOf<Boolean?>(null) }
    var webDataAvailable by remember(context, game?.id, game?.folderUri) { mutableStateOf<Boolean?>(null) }
    var webCheckFailed by remember(context, game?.id, game?.folderUri) { mutableStateOf(false) }
    val renpy = if (showRenpy) game?.androidEdition?.renpyVersion?.let(galRenpyReleases::get) else null
    var localArchives by remember(context, renpy) { mutableStateOf<Int?>(null) }
    var checkRequest by remember(context, game?.id) { mutableStateOf(0) }
    LaunchedEffect(context, lifecycle, runtimes, showWebCore, renpy, game?.id, game?.folderUri, game?.engine, checkRequest) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshots = emptyMap()
            // A slow or inaccessible third-party core provider should not block
            // the other runtime cards. Publish each result on the composition dispatcher.
            runtimes.forEach { runtime ->
                launch {
                    val result = inspectRuntime(context, runtime.runner, game?.engine)
                    snapshots = snapshots + (runtime.runner to result)
                }
            }
            if (renpy != null) launch {
                localArchives = null
                localArchives = try {
                    withContext(Dispatchers.IO) { countGalRenpyArchives(context, renpy) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    -1
                }
            }
            if (showWebCore) launch {
                webCheckFailed = false
                webCoreInstalled = null
                webDataAvailable = null
                webDataAvailable = game == null || game.folderUri?.let { androidKirikiriWebDataAvailable(context, it) } == true
                try {
                    webCoreInstalled = withContext(Dispatchers.IO) { isGalgameWebCoreInstalled(context) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    webCheckFailed = true
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (runtimes.isNotEmpty() || showWebCore) {
            val checking = snapshots.size < runtimes.size || showWebCore && !webCheckFailed && webCoreInstalled == null
            MotionTextButton(onClick = { checkRequest++ }, enabled = !checking) {
                Text(if (checking) "正在检查运行环境…" else "重新检查运行环境")
            }
        }
        if (runtimes.isNotEmpty() && (downloads.restoreFailed || downloads.saveFailed)) {
            val scope = rememberCoroutineScope()
            MotionTextButton(onClick = { scope.launch { downloads.retryReceipts() } }) {
                Text(if (downloads.restoreFailed) "下载记录读取失败 · 重新读取" else "下载记录未保存 · 重试保存")
            }
        }
        if (showWebCore) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(GAL_WEB_TITLE, style = MaterialTheme.typography.titleMedium)
                Text(if (webDataAvailable == false) "此发行版无法通过当前网页核心的游戏资源检查。" else "Kirikiri SDL2 · 按需下载，在 Kayo 内运行。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (webCheckFailed) Text("核心状态读取失败，请检查本机存储后重新检查。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                else if (webDataAvailable != false) MotionButton(
                    enabled = webDataAvailable == true && webCoreInstalled != null,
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
        if (showRenpy) {
            if (showWebCore) HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Ren’Py", style = MaterialTheme.typography.titleMedium)
                Text("由 Kayo 加载与游戏发行版匹配的官方 Web 核心。", style = MaterialTheme.typography.bodySmall)
                fun prepare(version: String) {
                    if (!openGalRenpySetup(context, version)) onNotice("无法打开 Ren’Py 核心管理。")
                }
                if (game == null) {
                    var choosing by remember { mutableStateOf(false) }
                    MotionTextButton(onClick = { choosing = true }) { Text("选择预装版本") }
                    if (choosing) GalPanel("预装 Ren’Py 版本", { choosing = false }) {
                        val families = remember { galRenpyReleases.keys.toList().asReversed().groupBy { it.substringBeforeLast('.') } }
                        val options = remember(families) { families.keys.toList() }
                        var family by remember { mutableStateOf(options.first()) }
                        Text("版本系列", style = MaterialTheme.typography.labelLarge)
                        FittedChoiceTabs(options, options.indexOf(family), { family = options[it] }, true, Modifier.fillMaxWidth())
                        Text("Ren’Py $family · 选择与游戏一致的版本", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            families[family].orEmpty().forEach { version ->
                                MotionTextButton(onClick = { choosing = false; prepare(version) }) { Text(version) }
                            }
                        }
                    }
                } else if (renpy != null) {
                    Text(when (localArchives) {
                        null -> "正在读取本机组件…"
                        -1 -> "未能读取本机组件，请核对可用空间。"
                        2 -> "两个组件均在本机，启动时会重新校验。"
                        else -> "已有 $localArchives / 2 个组件，准备或启动时需要联网。"
                    }, style = MaterialTheme.typography.bodySmall)
                    MotionTextButton(onClick = { prepare(renpy.version) }) {
                        Text(if (localArchives == 2) "核对并修复 Ren’Py ${renpy.version}" else "准备 Ren’Py ${renpy.version}")
                    }
                } else Text("请先重新识别游戏目录，确认发行版使用的 Ren’Py 版本。", style = MaterialTheme.typography.bodySmall)
            }
        }
        native.forEach { candidate ->
            if (showWebCore || showRenpy || candidate != native.first()) HorizontalDivider()
            GalNativeCoreManagement(context, candidate, game, library, onNotice)
        }
        runtimes.forEachIndexed { index, runtime ->
            if (showWebCore || showRenpy || native.isNotEmpty() || index > 0) HorizontalDivider()
            GalRuntimeRow(context, game, runtime, snapshots[runtime.runner], downloads, onNotice, onPlayReady)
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
    onPlayReady: ((prepareEngineCore: Boolean) -> Unit)?,
) {
    val scope = rememberCoroutineScope()
    val asset = runtime.download
    val installed = snapshot?.install
    val version = installed?.version?.filterNot(Char::isISOControl)?.trim()?.take(48)?.takeIf(String::isNotBlank)
    val transfer = downloads.states[asset.key]
    val compatibleAbi = Build.SUPPORTED_ABIS.any { it in runtime.supportedAbis }
    var verifying by remember(asset.key) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun requestInstall(file: GalDownloadedFile) {
        val expected = downloads.states[asset.key] ?: return
        if (expected.file != file || expected.fileIssue != null || expected.phase != GalDownloadPhase.READY ||
            verifying || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        verifying = true
        scope.launch {
            try {
                if (!context.packageManager.canRequestPackageInstalls()) {
                    val opened = openInstallSourceSettings(context)
                    onNotice(if (opened) "在系统设置授权后，返回这里安装组件。" else "系统暂时无法打开安装权限设置。")
                    return@launch
                }
                val digest = requireNotNull(asset.sha256)
                val verified = verifyAndroidGalRuntimeApk(context, file, digest)
                if (downloads.states[asset.key] !== expected) return@launch
                if (!verified) {
                    downloads.markVerificationFailed(asset.key, expected)
                } else if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    !openAndroidGalRuntimeInstaller(context, file, digest)) {
                    onNotice("无法打开系统安装器。")
                }
            } finally { verifying = false }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(runtime.name, style = MaterialTheme.typography.titleMedium)
        Text(runtime.description, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            when {
                snapshot == null -> "正在检查安装状态…"
                snapshot.failed -> "暂时无法读取安装状态，请重新检查运行环境。"
                installed == null && !compatibleAbi -> "此发布包不支持当前设备架构"
                installed == null -> "未安装 · ${runtime.version} · 约 ${runtime.sizeMiB} MB"
                installed.launchAvailable -> "已安装" + version?.let { " · $it" }.orEmpty()
                else -> "已安装" + version?.let { " · $it" }.orEmpty() + " · 外部启动入口不可用"
            },
            style = MaterialTheme.typography.bodySmall,
        )

        if (runtime.runner == GalRunner.ENGINEHOST && installed != null) {
            val cores = snapshot?.coreLabels
            Text(
                when {
                    cores == null -> "暂时无法读取已安装核心。"
                    cores.isEmpty() -> "还未安装核心"
                    else -> "已安装核心 · ${cores.joinToString("、")}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (installed?.launchAvailable == true) {
            val prepare = runtime.runner == GalRunner.ENGINEHOST && game?.folderUri != null && snapshot?.coreLabels.isNullOrEmpty()
            if (onPlayReady != null) {
                if (prepare) Text("由 Enginehost 检查所需核心，缺少时可能联网安装。", style = MaterialTheme.typography.bodySmall)
                MotionButton(onClick = {
                    if (lifecycle.currentState == Lifecycle.State.RESUMED) onPlayReady(prepare)
                }) { Text(if (prepare) "准备所需核心并启动" else "开始游戏") }
                if (prepare) MotionTextButton(onClick = {
                    if (lifecycle.currentState == Lifecycle.State.RESUMED) onPlayReady(false)
                }) { Text("仅尝试启动，不安装核心") }
            } else if (game != null) {
                Text("请先保存游戏位置和运行设置，再从作品页启动。", style = MaterialTheme.typography.bodySmall)
            }
        } else if (snapshot != null && !snapshot.failed && compatibleAbi) {
            when (transfer?.phase) {
                GalDownloadPhase.PREPARING -> Unit
                GalDownloadPhase.WAITING, GalDownloadPhase.TRANSFERRING -> {
                    val current = requireNotNull(transfer)
                    val received = current.received
                    val total = current.total?.takeIf { it > 0 }
                    val amount = "已接收 ${galTransferAmount(received)}"
                    if (current.phase == GalDownloadPhase.WAITING) {
                        if (!current.cancelling) MotionTextButton(onClick = { downloads.toggleWaiting(asset.key, current) }) {
                            Text(if (current.held) "已暂停 · 继续排队" else "等待下载 · 暂停排队")
                        }
                    } else if (total == null) GalLoadingLine(amount)
                    else {
                        LinearProgressIndicator(
                            progress = { (received.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("$amount / ${galTransferAmount(total)}", style = MaterialTheme.typography.bodySmall)
                    }
                    MotionTextButton(onClick = { downloads.cancel(asset.key, current) }, enabled = !current.cancelling) {
                        Text(if (current.cancelling) "正在取消…" else "取消下载")
                    }
                }
                GalDownloadPhase.READY -> transfer?.file?.let { file ->
                    if (transfer.fileIssue != null) {
                        GalFileRecovery(downloads, asset.key, transfer) { candidate ->
                            val digest = asset.sha256
                            digest != null && verifyAndroidGalRuntimeApk(context, candidate, digest)
                        }
                    } else MotionButton(enabled = !verifying, onClick = { requestInstall(file) }) {
                        Text(if (verifying) "正在校验安装包…" else "安装组件")
                    }
                }
                GalDownloadPhase.FAILED, null -> {
                    val offline = rememberGalOffline(context)
                    if (transfer != null) GalTransferFailure(transfer)
                    RecoveryHint(active = offline || transfer?.connectionIssue == true)
                    MotionButton(enabled = downloads.restored && !offline, onClick = {
                        if (galOffline(context) || downloads.states[asset.key] !== transfer ||
                            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@MotionButton
                        downloads.start(asset) {
                            downloads.states[asset.key]?.file?.let(::requestInstall)
                        }
                    }) {
                        Text(if (offline) "联网后下载" else if (transfer == null) "下载并安装" else "重新下载并安装")
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun readEnginehostCores(context: PlatformContext, engine: GalEngine?): List<String>? {
    val family = when (engine) {
        GalEngine.KIRIKIRI -> "kirikiri2"
        GalEngine.RENPY -> "renpy"
        GalEngine.NSCRIPTER -> "nscripter"
        GalEngine.TYRANO -> "html"
        GalEngine.RPG_MAKER -> "rpgmaker"
        GalEngine.BGI -> "buriko"
        else -> null
    }
    return try {
        val provider = context.packageManager.resolveContentProvider(ENGINEHOST_CAPABILITIES, 0) ?: return null
        if (provider.packageName != "dev.enginehost" || !provider.exported) return null
        val uri = Uri.parse("content://$ENGINEHOST_CAPABILITIES/installed")
        context.contentResolver.query(uri, arrayOf("engine", "runtimeVersion"), null, null, null)?.use { cursor ->
            val engineColumn = cursor.getColumnIndex("engine")
            if (engineColumn < 0) return null
            val versionColumn = cursor.getColumnIndex("runtimeVersion")
            buildList {
                var rows = 0
                while (rows < 48 && cursor.moveToNext()) {
                    rows += 1
                    val id = cursor.getString(engineColumn)?.take(32)?.filterNot(Char::isISOControl)
                        ?.trim()?.takeIf(String::isNotBlank) ?: continue
                    if (family != null && id != family) continue
                    val name = when (id) {
                        "kirikiri2" -> "吉里吉里"
                        "renpy" -> "Ren’Py"
                        "nscripter" -> "ONS"
                        "rpgmaker" -> "RPG Maker"
                        "buriko" -> "BGI"
                        "html" -> if (engine == GalEngine.TYRANO) "Tyrano" else "HTML"
                        "cmvs" -> "CMVS"
                        else -> id
                    }
                    val version = if (versionColumn < 0) null else cursor.getString(versionColumn)?.take(24)
                        ?.filterNot(Char::isISOControl)?.trim()?.takeIf(String::isNotBlank)
                    val label = name + version?.let { " $it" }.orEmpty()
                    if (label !in this) add(label)
                }
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Package installation was confirmed independently of this provider.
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

private val galKirikiriCopyright = """
    Copyright (C) Kirikiri SDL2 Developers

    Permission is hereby granted, free of charge, to any person obtaining a copy
    of this software and associated documentation files (the "Software"), to deal
    in the Software without restriction, including without limitation the rights
    to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
    copies of the Software, and to permit persons to whom the Software is
    furnished to do so, subject to the following conditions:

    The above copyright notice and this permission notice shall be included in
    all copies or substantial portions of the Software.

    THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
    IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
    FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL
    THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
    LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
    OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
    THE SOFTWARE.
""".trimIndent()

@Composable
internal fun GalWebCoreManagement(context: PlatformContext, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var state by remember(context) { mutableStateOf<GalWebCoreState?>(null) }
    var operation by remember(context) { mutableStateOf<Job?>(null) }
    var working by remember(context) { mutableStateOf<String?>(null) }
    var error by remember(context) { mutableStateOf<String?>(null) }
    var sources by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    val amounts = remember(context) { MutableStateFlow<Float?>(null) }
    val progress by amounts.collectAsState()
    LaunchedEffect(context, refresh) {
        try {
            state = galWebCoreState(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.galRuntimeMessage("无法读取核心目录。")
        }
    }

    fun select(version: GalWebCoreVersion) {
        val expectedRevision = state?.revision ?: return
        if (working != null) return
        error = null
        working = version.commit
        amounts.value = null
        operation = scope.launch {
            try {
                state = selectGalWebCore(context, version, expectedRevision) { amounts.value = it }
            } catch (cancelled: CancellationException) {
                refresh++
                throw cancelled
            } catch (failure: IOException) {
                refresh++
                error = "无法完成下载，请检查网络连接和设备可用空间。"
            } catch (failure: Exception) {
                refresh++
                error = failure.galRuntimeMessage("准备核心失败，请重试。")
            } finally {
                working = null
                operation = null
            }
        }
    }

    val current = state
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(GAL_WEB_TITLE, style = MaterialTheme.typography.headlineMedium)
            Text("从 Kirikiri SDL2 官方制品准备 WebAssembly 核心。可保留多个版本，离线切换。",
                style = MaterialTheme.typography.bodyMedium)
            if (current == null && error == null) {
                MotionBusyIndicator()
                Text("正在校验本机核心")
            }
            val active = current?.active?.version
            if (active != null) Text(if (current.requested != null && current.requested != active.commit)
                "原选核心校验失败，下次启动将回退至 · ${active.date}"
                else "当前使用 · ${active.date} · ${active.commit.take(8)}",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleSmall)
            galWebCoreVersions.forEach { version ->
                val cached = current?.installed?.contains(version.commit) == true
                val selected = active?.commit == version.commit
                HorizontalDivider()
                Text(if (version.archiveId != null) "官方开发构建 · ${version.date}"
                    else "官方历史 Web 构建 · ${version.date}", style = MaterialTheme.typography.titleMedium)
                val bytes = version.downloadBytes
                val mebibytes = (bytes * 10 / 1_048_576).let { "${it / 10}.${it % 10} MiB" }
                Text(version.commit.take(8) + " · " + if (cached) "本机文件已核验" else "下载 $mebibytes",
                    style = MaterialTheme.typography.bodySmall)
                if (working == version.commit) {
                    val fraction = progress
                    if (fraction == null) MotionBusyIndicator()
                    else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                    Text(if (fraction == null || fraction >= 1f) "正在校验文件与版本设置…" else "正在接收核心…",
                        style = MaterialTheme.typography.bodySmall)
                    MotionTextButton(onClick = { operation?.cancel() }) { Text("取消") }
                } else if (!selected || current?.requested != null && current.requested != version.commit) {
                    val rollback = cached && current?.previous == version.commit
                    MotionButton(enabled = current != null && working == null, onClick = { select(version) }) {
                        Text(when {
                            rollback -> "回退到此版本"
                            cached -> "使用此版本"
                            active == null -> "下载并使用"
                            else -> "下载并切换"
                        })
                    }
                }
            }
            error?.let { message ->
                Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                if (current == null) MotionTextButton(onClick = { error = null; refresh++ }) { Text("重新检查") }
            }
            MotionTextButton(onClick = { sources = true }) { Text("制品来源与许可证") }
            MotionTextButton(onClick = onBack) { Text("返回游戏库") }
        }
    }
    if (sources) GalPanel("Kirikiri SDL2 · 制品来源", onDismiss = { sources = false }) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("发行 ZIP 及装入的每个文件均按 Kayo 内固定的 SHA-256 核验。历史 Web 文件来自官方仓库的固定提交。上游没有为这两份制品提供单独的发布签名。")
                galWebCoreVersions.forEach { version ->
                    Text(version.date + " · " + version.commit, style = MaterialTheme.typography.bodySmall)
                    version.archiveSha256?.let { Text("ZIP SHA-256 · $it", style = MaterialTheme.typography.bodySmall) }
                    MotionTextButton(onClick = {
                        if (!openPlatformUrl(context, "${version.source}/tree/${version.commit}")) {
                            error = "无法打开上游源代码。"
                            sources = false
                        }
                    }) { Text("查看 ${version.date} 上游提交") }
                }
                Text("Kirikiri SDL2 的 src 源代码采用 MIT 许可证。随核心使用的第三方组件采用各自的许可证。")
                Text(galKirikiriCopyright, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
