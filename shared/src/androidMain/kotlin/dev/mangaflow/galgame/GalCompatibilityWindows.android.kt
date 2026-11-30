package dev.mangaflow.galgame

import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import dev.mangaflow.platform.PlatformContext
import java.io.DataInputStream
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal const val galHitodePackage = "org.hitode.launcher"

private fun localWindowsTree(raw: String): Uri? = Uri.parse(raw).takeIf {
    it.scheme == "content" && it.authority == "com.android.externalstorage.documents" && DocumentsContract.isTreeUri(it) &&
        it.encodedQuery == null && it.encodedFragment == null
}

private fun peMachine(input: InputStream): String? {
    val data = DataInputStream(input.buffered())
    fun ByteArray.word(at: Int) = (this[at].toInt() and 255) or ((this[at + 1].toInt() and 255) shl 8)
    val dos = ByteArray(64).also(data::readFully)
    if (dos.word(0) != 0x5a4d) return null
    val start = dos.word(60).toLong() or (dos.word(62).toLong() shl 16)
    if (start !in 64L..(4L * 1024 * 1024)) return null
    fun skipExactly(bytes: Int) {
        var left = bytes
        while (left > 0) {
            val skipped = data.skipBytes(left)
            if (skipped == 0) { data.readByte(); left-- } else left -= skipped
        }
    }
    skipExactly((start - 64L).toInt())
    val header = ByteArray(26).also(data::readFully)
    val sections = header.word(6)
    val optionalSize = header.word(20)
    val flags = header.word(22)
    if (header.word(0) != 0x4550 || header.word(2) != 0 || sections !in 1..96 ||
        flags and 2 == 0 || flags and 0x2000 != 0) return null
    val machine = when {
        header.word(4) == 0x014c && header.word(24) == 0x10b && optionalSize >= 96 -> "x86"
        header.word(4) == 0x8664 && header.word(24) == 0x20b && optionalSize >= 112 -> "x64"
        else -> return null
    }
    skipExactly(optionalSize - 2)
    data.readFully(ByteArray(sections * 40))
    return machine
}

private suspend fun readWindowsMachine(files: AndroidGalGameFiles, name: String): String? {
    val exe = galRelativePath(name)?.takeIf { it.endsWith(".exe", ignoreCase = true) } ?: return null
    return try {
        val entry = files.resolve(exe)?.takeUnless { it.directory } ?: return null
        files.open(entry).use(::peMachine)
    } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
}

internal suspend fun inspectGalWindowsExecutables(context: PlatformContext, folder: GalFolder): Map<String, String> =
    withContext(Dispatchers.IO) {
        val files = androidGalGameFiles(context, folder.uri)
        buildMap {
            for (exe in folder.executables.distinct().take(128)) {
                currentCoroutineContext().ensureActive()
                readWindowsMachine(files, exe)?.let { put(exe, it) }
            }
        }
    }

/** Read the selected executable again immediately before an external handoff. */
internal suspend fun validateGalWindowsLaunch(context: PlatformContext, game: GalGame, runner: GalRunner): String? =
    withContext(Dispatchers.IO) {
        val folder = game.folderUri ?: return@withContext "请先选择 Windows 游戏原目录。"
        val exe = game.executable ?: return@withContext "请选择具体的游戏 EXE。"
        if (localWindowsTree(folder) == null) return@withContext "请用系统文件选择器选择内部存储或 SD 卡上的游戏原目录。"
        val files = try { androidGalGameFiles(context, folder) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { return@withContext "本地目录授权已失效，请重新选择游戏目录。" }
        val machine = readWindowsMachine(files, exe)
            ?: return@withContext "无法核实该 EXE 的 x86/x64 PE 文件头或目录授权，请重新选择。"
        val registered = game.androidEdition?.windowsExecutables?.get(exe)
        when {
            registered != null && registered != machine -> "启动文件架构已变更，请重新扫描目录。"
            runner == GalRunner.HITODE && machine != "x86" -> "Hitode 的客体仅支持 32 位 x86。"
            runner == GalRunner.HITODE && "arm64-v8a" !in Build.SUPPORTED_ABIS -> "Hitode 需要 ARM64 Android 设备。"
            runner != GalRunner.HITODE && runner != GalRunner.WINLATOR -> "请选择已配置的 Windows 兼容工具。"
            else -> null
        }
    }

internal suspend fun launchGalHitode(context: PlatformContext, game: GalGame): GalLaunchResult {
    validateGalWindowsLaunch(context, game, GalRunner.HITODE)?.let { return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, it) }
    val intent = withContext(Dispatchers.IO) { findGalAppIntent(context, galHitodePackage) }
        ?: return GalLaunchResult(GalLaunchStatus.RUNNER_MISSING, "本机没有可打开的 Hitode 游戏库。")
    return withContext(Dispatchers.Main.immediate) {
        // The upstream manifest exposes a launcher and SAF provider, with no per-game launch contract.
        if (startRunner(context, intent)) GalLaunchResult(GalLaunchStatus.SETUP_REQUIRED, "已打开 Hitode 游戏库，请在其中选择此作品目录。")
        else GalLaunchResult(GalLaunchStatus.FAILED, "Hitode 游戏库无法打开。")
    }
}

internal suspend fun galWindowsExeFingerprint(context: PlatformContext, game: GalGame): String? = withContext(Dispatchers.IO) {
    val folder = game.folderUri ?: return@withContext null
    val exe = game.executable ?: return@withContext null
    try {
        val files = androidGalGameFiles(context, folder)
        val entry = files.resolve(exe)?.takeUnless { it.directory } ?: return@withContext null
        val hash = MessageDigest.getInstance("SHA-256")
        files.open(entry).use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        hash.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
}
