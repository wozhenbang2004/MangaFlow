package dev.mangaflow.galgame

import android.content.Context
import android.os.Build
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date

internal data class GalEvidenceDevice(val graphics: GalHostGraphics, val fingerprint: String?)

/** Called on I/O or the provider's Binder thread. The shared EGL query runs once per process. */
internal fun galEvidenceDevice(context: Context): GalEvidenceDevice {
    val graphics = try { galHostGraphics(context) } catch (_: RuntimeException) { GalHostGraphics(null, null, null) }
    val gpu = graphics.renderer?.takeIf { it.isNotBlank() }
    val build = Build.FINGERPRINT?.takeUnless { it.isBlank() || it == Build.UNKNOWN }
    return GalEvidenceDevice(graphics, if (gpu != null && build != null)
        evidenceHash(build, gpu, graphics.gl.orEmpty(), graphics.vulkan.orEmpty()) else null)
}

private fun evidenceHash(vararg fields: String): String =
    MessageDigest.getInstance("SHA-256").digest(fields.joinToString("\u0000").toByteArray(Charsets.UTF_8))
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal fun htmlEvidenceEntry(entry: String, scripts: String) = evidenceHash(entry, scripts)

internal fun galWebViewCore(base: String): String? = try {
    WebView.getCurrentWebViewPackage()?.let { provider ->
        val pkg = provider.packageName?.takeIf { it.isNotBlank() } ?: return@let null
        val version = provider.galVersionCode().takeIf { it > 0 } ?: return@let null
        "$base · $pkg " + provider.versionName.orEmpty() + " ($version)"
    }
} catch (_: RuntimeException) { null }

internal fun galKiriWebCoreName(core: GalInstalledWebCore): String? =
    galWebViewCore(GAL_WEB_TITLE + " · " + core.version.date + " · " + core.version.commit.take(12))

internal fun galNativeCoreName(context: Context, core: GalNativeCore): String? {
    val info = context.packageManager.galInstalledPackage(core.packageName) ?: return null
    val valid = try { isKayoGalCore(context, info, core) } catch (_: Exception) { false }
    if (!valid || info.galVersionCode() <= 0) return null
    return core.runner.title + " · " + info.packageName + " " + info.versionName.orEmpty() + " (" + info.galVersionCode() + ")"
}

internal fun GalEvidenceDevice.session(context: Context, gameId: String, edition: String, core: String?,
    folder: String, runner: GalRunner, entry: String = ""): GalHostSession {
    val group = if (core != null && fingerprint != null) evidenceHash(edition, core, fingerprint) else null
    return GalHostSession(context, gameId, edition, core ?: (runner.title + " · 组件版本未确认"), group,
        evidenceHash(folder, runner.name, entry))
}

private enum class RuntimeCheck(val title: String, val observed: String) {
    STORY("进入故事正文", "已看到正文"), LOAD("退出重开后读取存档", "已重开并读到原存档"),
    VOICE("角色语音", "已听到语音"), MOVIE("过场播放", "已看到过场"),
}

private enum class PlayerResult(val title: String) { UNTRIED("未测"), PASS("通过"), ISSUE("遇到问题") }

private data class PlayerObservation(val result: PlayerResult, val at: Long, val session: String?)
private data class EvidenceView(val receipt: GalHostReceipt?, val device: GalEvidenceDevice, val problem: String?)
private const val EvidencePrefs = "gal_runtime_player_observations_v1"

private suspend fun runtimeEvidence(context: Context, game: GalGame, runner: GalRunner): EvidenceView = withContext(Dispatchers.IO) {
    val device = galEvidenceDevice(context)
    val receipt = galReceiptForGame(context, game.id)
    val folder = game.folderUri
    val version = game.androidEdition?.renpyVersion
    val entry = when (runner) {
        GalRunner.RENPY -> version.orEmpty()
        GalRunner.LOCAL_HTML -> htmlEvidenceEntry(game.androidEdition?.htmlEntry.orEmpty(), game.androidEdition?.htmlIdentity.orEmpty())
        else -> ""
    }
    val core = when (runner) {
        GalRunner.KIRIKIRI_WEB -> galWebCoreState(context).active?.let(::galKiriWebCoreName)
        GalRunner.KIRIKIRI_NATIVE, GalRunner.ONS_NATIVE -> GalNativeCore.entries.firstOrNull { it.runner == runner }
            ?.let { galNativeCoreName(context, it) }
        GalRunner.RENPY -> version?.takeIf { it in galRenpyReleases }?.let { galWebViewCore("Ren’Py $it") }
        GalRunner.LOCAL_HTML -> galWebViewCore("本地网页 · " + game.engine.title)
        else -> null
    }
    val problem = when {
        device.fingerprint == null -> "设备构建或 GPU 未能确认，暂不能关联实测记录。"
        core == null -> "所选核心的本机版本未能确认。"
        receipt == null || folder == null -> "先用所选核心运行这份发行版，再记录实测结果。"
        receipt.directoryBinding != evidenceHash(folder, runner.name, entry) || receipt.core != core ||
            receipt.evidenceGroup != evidenceHash(receipt.editionId, core, device.fingerprint) ->
            "上次会话与当前目录、核心版本或设备环境不匹配。请重新打开游戏后记录。"
        receipt.closedAt != null && game.requestedRunner == runner && game.lastRequestAt > receipt.closedAt ->
            "正在等待最近一次启动的宿主回执。"
        else -> null
    }
    EvidenceView(receipt, device, problem)
}

private fun readPlayerResults(context: Context, group: String): Map<RuntimeCheck, PlayerObservation> {
    val prefs = context.getSharedPreferences(EvidencePrefs, Context.MODE_PRIVATE)
    return buildMap { for (item in RuntimeCheck.entries) {
        val slot = group + "/" + item.name
        val value = prefs.getString(slot, null)
        val result = PlayerResult.entries.firstOrNull { it.name == value } ?: continue
        put(item, PlayerObservation(result, prefs.getLong("$slot/at", 0L), prefs.getString("$slot/session", null)))
    } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalRuntimeEvidence(game: GalGame) {
    val runner = resolveGalRunner(game)
    if (!runner.inKayo || game.folderUri == null) return
    val context = LocalMangaContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    key(game.id, game.folderUri, game.androidEdition, game.engine, runner) {
        var expanded by remember { mutableStateOf(false) }
        MotionTextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起实玩记录" else "实玩记录") }
        if (!expanded) return@key
        var state by remember { mutableStateOf<EvidenceView?>(null) }
        var message by remember { mutableStateOf<String?>(null) }
        var results by remember { mutableStateOf(emptyMap<RuntimeCheck, PlayerObservation>()) }
        var editing by remember { mutableStateOf<RuntimeCheck?>(null) }
        var writing by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(context, lifecycle, game.lastRequestAt) {
            state = null
            message = null
            editing = null
            if (lifecycle != Lifecycle.State.RESUMED) return@LaunchedEffect
            try {
                val current = runtimeEvidence(context, game, runner)
                val group = current.receipt?.evidenceGroup
                results = if (group != null && current.problem == null) withContext(Dispatchers.IO) {
                    readPlayerResults(context, group)
                } else emptyMap()
                state = current
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "无法读取本机核心或设备记录。" }
        }
        val current = state
        val receipt = current?.receipt
        val group = receipt?.evidenceGroup
        if (current == null || current.problem != null || receipt == null || group == null) {
            Text(current?.problem ?: message ?: "正在核对本机运行环境…", style = MaterialTheme.typography.bodySmall)
            return@key
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(receipt.core + "\n" + Build.MODEL + " · Android " + Build.VERSION.RELEASE + " (" + Build.ID + ") · " + current.device.graphics.renderer,
                style = MaterialTheme.typography.bodySmall)
            val whenRun = (receipt.firstFrameAt ?: receipt.closedAt)?.let { DateFormat.getDateTimeInstance().format(Date(it)) }
            Text(listOfNotNull("最近会话的发行版 " + receipt.editionId.takeLast(12), whenRun).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall)
            Text("引擎回执 · " + (if (receipt.firstFrameAt == null) "未收到游戏首帧" else "已呈现游戏首帧") +
                " · " + (receipt.saveResult ?: "等待退出回执"), style = MaterialTheme.typography.bodySmall)
            Text("玩家实测", style = MaterialTheme.typography.labelLarge)
            for (item in RuntimeCheck.entries) {
                val observation = results[item]
                val value = observation?.result ?: PlayerResult.UNTRIED
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    MotionTextButton(onClick = { editing = if (editing == item) null else item },
                        modifier = Modifier.semantics { contentDescription = item.title + "，" + value.title },
                        enabled = !writing && lifecycle == Lifecycle.State.RESUMED) { Text(value.title) }
                }
                if (editing == item) {
                    if (observation != null && observation.at > 0) {
                        val origin = if (observation.session == receipt.sessionId) "本次会话" else "同一组合的较早会话"
                        Text("手动记录 · $origin · " + DateFormat.getDateTimeInstance().format(Date(observation.at)),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (item == RuntimeCheck.LOAD && !receipt.previousClosedFrame) Text(
                        "未收到同组合前次出帧并结束的回执。请按亲自退出、重开并读档的结果记录。",
                        style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PlayerResult.entries.forEach { choice ->
                            FilterChip(selected = value == choice, enabled = !writing && lifecycle == Lifecycle.State.RESUMED,
                                onClick = {
                                writing = true
                                message = null
                                scope.launch {
                                    try {
                                        val verified = runtimeEvidence(context, game, runner)
                                        check(verified.problem == null && verified.receipt?.sessionId == receipt.sessionId &&
                                            verified.receipt?.evidenceGroup == group) { "会话或运行环境已变化，请重新展开实玩记录。" }
                                        val mark = PlayerObservation(choice, System.currentTimeMillis(), receipt.sessionId)
                                        withContext(Dispatchers.IO) {
                                            val edit = context.getSharedPreferences(EvidencePrefs, Context.MODE_PRIVATE).edit()
                                            val slot = group + "/" + item.name
                                            if (choice == PlayerResult.UNTRIED) edit.remove(slot).remove("$slot/at").remove("$slot/session")
                                            else edit.putString(slot, choice.name).putLong("$slot/at", mark.at).putString("$slot/session", mark.session)
                                            check(edit.commit()) { "无法保存实测记录。" }
                                        }
                                        results = if (choice == PlayerResult.UNTRIED) results - item else results + (item to mark)
                                        editing = null
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (failure: Exception) { message = failure.message ?: "无法保存实测记录。" }
                                    finally { writing = false }
                                }
                            }, label = { Text(if (choice == PlayerResult.PASS) item.observed else choice.title) })
                        }
                    }
                }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
    }
}
