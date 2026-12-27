package dev.mangaflow.galgame

import android.content.Context
import android.system.Os
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

private val nativeUndo = Regex("\\.before-restore-[0-9a-f]{64}")
private const val nativeLimit = 768L * 1024 * 1024

// Only the provider and core-switch code publish these private archives. Both replace
// a complete file by rename under mutation. Track that identity as well as its contents.
private data class NativeCopy(val file: File, val inode: Long, val size: Long, val time: Long) {
    val label: String get() = if (file.name.endsWith(".before-switch")) "切换核心前" else "恢复前"
    val detail: String get() = formatInstantMillis(time, "yyyy-MM-dd HH:mm:ss") + " · " + galTransferAmount(size)
}

private fun File.nativeCopy(): NativeCopy {
    check(isFile && canonicalFile == this)
    val stat = Os.stat(path)
    check(stat.st_size in 1L..nativeLimit)
    return NativeCopy(this, stat.st_ino, stat.st_size, lastModified())
}

private data class NativeChoice(val edition: String, val active: NativeCopy, val saved: NativeCopy)
private data class NativeCheck(val choice: NativeChoice, val liveHash: String, val savedHash: String, val files: Int)

private fun availableNativeCopies(context: Context, game: GalGame, core: GalNativeCore): List<NativeChoice> {
    val folder = game.folderUri ?: return emptyList()
    val edition = GalNativeProvider.lastEdition(context, core, game.id, folder) ?: return emptyList()
    val file = nativeSaveFile(context, core, game.id, edition)
    if (!file.isFile) return emptyList()
    val active = file.nativeCopy()
    return checkNotNull(file.parentFile?.listFiles()).mapNotNull { candidate ->
        val suffix = candidate.name.takeIf { it.startsWith(file.name) }?.removePrefix(file.name) ?: return@mapNotNull null
        if (suffix != ".before-switch" && suffix != ".before-restore" && !nativeUndo.matches(suffix)) return@mapNotNull null
        NativeChoice(edition, active, candidate.nativeCopy())
    }.sortedByDescending { it.saved.time }
}

private fun NativeChoice.requireCurrent(context: Context, game: GalGame, core: GalNativeCore) {
    check(!GalNativeProvider.ownsGame(context, core, game.id))
    check(GalNativeProvider.lastEdition(context, core, game.id, checkNotNull(game.folderUri)) == edition)
    check(active == active.file.nativeCopy() && saved == saved.file.nativeCopy())
}

private suspend fun NativeCopy.digest(): String =
    checkNotNull(file.inputStream().use { it.galPackageInfo(size) }?.sha256)

private suspend fun checkNativeCopy(
    context: Context, game: GalGame, core: GalNativeCore, choice: NativeChoice,
): NativeCheck = withContext(Dispatchers.IO) {
    synchronized(GalNativeProvider.mutation) { choice.requireCurrent(context, game, core) }
    val job = currentCoroutineContext()
    val count = requireNativeSaveArchive(choice.saved.file) { job.ensureActive() }
    val checked = NativeCheck(choice, choice.active.digest(), choice.saved.digest(), count)
    val name = choice.saved.file.name
    if (nativeUndo.matches(name.removePrefix(choice.active.file.name))) check(name.endsWith(checked.savedHash))
    synchronized(GalNativeProvider.mutation) { choice.requireCurrent(context, game, core) }
    checked
}

// Stage each copy before publishing either. Never rotate the selected backup out of
// existence when the user restores the previous undo copy, even after a process stop.
private suspend fun NativeCopy.stage(hash: String, temporary: File) {
    val job = currentCoroutineContext()
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        temporary.outputStream().use { out ->
            val buffer = ByteArray(128 * 1024)
            var bytes = 0L
            while (true) {
                job.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                bytes += count
                check(bytes <= size)
                digest.update(buffer, 0, count)
                out.write(buffer, 0, count)
            }
            check(bytes == size && digest.digest().galCloudHex() == hash)
            out.fd.sync()
        }
    }
}

private suspend fun restoreNativeCopy(
    context: Context, game: GalGame, core: GalNativeCore, reviewed: NativeCheck, foreground: () -> Boolean,
) = withContext(Dispatchers.IO) {
    val choice = reviewed.choice
    check(reviewed.liveHash != reviewed.savedHash)
    val observed = GalNativeProvider.readEdition(context, core, checkNotNull(game.folderUri))
    check(observed == choice.edition)
    val active = choice.active.file
    val undo = File(active.path + ".before-restore-" + reviewed.liveHash)
    val existing = if (undo.exists()) undo.nativeCopy().also { check(it.digest() == reviewed.liveHash) } else null
    val stage = File.createTempFile("restore-", ".part", active.parentFile)
    var protection: File? = null
    try {
        choice.saved.stage(reviewed.savedHash, stage)
        if (existing == null) {
            val stagedUndo = File.createTempFile("protect-", ".part", active.parentFile)
            protection = stagedUndo
            choice.active.stage(reviewed.liveHash, stagedUndo)
        } else check(choice.active.digest() == reviewed.liveHash)
        withContext(Dispatchers.Main.immediate) { check(foreground()) }
        val job = currentCoroutineContext()
        synchronized(GalNativeProvider.mutation) {
            job.ensureActive()
            choice.requireCurrent(context, game, core)
            if (existing != null) check(existing == undo.nativeCopy())
            else Files.move(checkNotNull(protection).toPath(), undo.toPath())
            Os.rename(stage.path, active.path)
        }
    } finally {
        stage.delete()
        protection?.delete()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalNativeSnapshotControls(
    context: Context, game: GalGame, core: GalNativeCore, library: GalGameLibrary, onNotice: (String) -> Unit,
) {
    val owner = LocalLifecycleOwner.current.lifecycle
    val lifecycle by owner.currentStateAsState()
    val scope = rememberCoroutineScope()
    var revision by remember { mutableStateOf(0) }
    var writing by remember { mutableStateOf(false) }
    var committing by remember { mutableStateOf(false) }
    var operation by remember { mutableStateOf<Job?>(null) }
    val current = library.items?.firstOrNull { it.id == game.id && it.sameSaveLink(game) } ?: return
    val eligible = !library.isStarting(game.id) && game.id !in library.activeSessions &&
        library.activeSaveGame == null && !hasLiveGalHost(game.id)
    var copies by remember(game, core, revision) { mutableStateOf(emptyList<NativeChoice>()) }
    var issue by remember(game, core, revision) { mutableStateOf<String?>(null) }
    var selected by remember(game, core, revision) { mutableStateOf<NativeChoice?>(null) }
    var limit by remember(game, core) { mutableStateOf(3) }
    LaunchedEffect(game, core, lifecycle, revision) {
        if (lifecycle != Lifecycle.State.RESUMED || writing) return@LaunchedEffect
        selected = null
        issue = null
        try {
            copies = withContext(Dispatchers.IO) { availableNativeCopies(context, game, core) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            copies = emptyList()
            issue = "存档快照暂时无法读取。"
        }
    }
    issue?.let { message ->
        MotionTextButton(onClick = { revision++ }) { Text("$message 重试") }
    }
    if (copies.isEmpty()) return
    Text("本机原生存档 · ${copies.size} 份快照", style = MaterialTheme.typography.labelLarge)
    for (choice in copies.take(limit)) {
        MotionTextButton(onClick = { selected = choice }, enabled = eligible && !writing && selected == null) {
            Text("核对${choice.saved.label} · ${choice.saved.detail}")
        }
    }
    if (limit < copies.size) MotionTextButton(onClick = { limit += 5 }) { Text("查看更多快照") }
    if (!eligible && !writing) Text("请先退出游戏，等待存档交回。", style = MaterialTheme.typography.bodySmall)
    val choice = selected ?: return
    var checked by remember(choice) { mutableStateOf<NativeCheck?>(null) }
    var problem by remember(choice) { mutableStateOf<String?>(null) }
    LaunchedEffect(choice) {
        try {
            checked = checkNativeCopy(context, game, core, choice)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = "快照无法核对或仍由运行组件使用。请退出游戏并刷新。"
        }
    }
    GalPanel("核对原生存档", { if (!writing) { selected = null; revision++ } },
        dismissEnabled = !writing, maximumWidth = 520.dp) {
        Text(game.title, style = MaterialTheme.typography.titleMedium)
        Text(core.runner.title, style = MaterialTheme.typography.labelMedium)
        Text("当前 · ${choice.active.detail}", style = MaterialTheme.typography.bodyMedium)
        Text("${choice.saved.label} · ${choice.saved.detail}", style = MaterialTheme.typography.bodyMedium)
        val proof = checked
        val unchanged = proof != null && proof.liveHash == proof.savedHash
        when {
            committing -> GalLoadingLine("正在切换存档…")
            writing -> GalLoadingLine("复核发行版并保护当前存档…")
            problem != null -> Text(problem.orEmpty(), color = MaterialTheme.colorScheme.error)
            proof == null -> GalLoadingLine("正在核对文件…")
            unchanged -> Text("两份存档相同，无需恢复。")
            else -> {
                Text(if (proof.files == 0) "所选快照为空，恢复后此版本将没有原生存档。" else "所选快照包含 ${proof.files} 个文件。")
                Text("将替换此版本的原生存档。当前内容会保留为「恢复前」快照，可再次选择。",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (writing) {
                MotionTextButton(onClick = { if (!committing) operation?.cancel() }, enabled = !committing) {
                    Text("取消核对")
                }
            } else MotionTextButton(onClick = { selected = null; revision++ }) { Text("返回") }
            if (proof != null && !unchanged && problem == null) MotionButton(onClick = {
                if (writing || selected !== choice || owner.currentState != Lifecycle.State.RESUMED) return@MotionButton
                writing = true
                operation = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        library.withSaveOperation(current) { stored ->
                            restoreNativeCopy(context, stored, core, proof) {
                                committing = selected === choice && owner.currentState == Lifecycle.State.RESUMED
                                committing
                            }
                        }
                        selected = null
                        revision++
                    } catch (cancelled: CancellationException) {
                        selected = null
                        revision++
                        throw cancelled
                    } catch (_: Exception) {
                        problem = "恢复未完成，请核对版本、运行状态、快照与可用空间。"
                        return@launch
                    } finally {
                        writing = false
                        committing = false
                        operation = null
                    }
                    onNotice("已恢复原生存档，替换前的内容已保留。")
                }.takeIf { it.isActive }
            }, enabled = eligible && !writing) { Text(if (proof.files == 0) "确认恢复空存档" else "确认恢复") }
        }
    }
}
