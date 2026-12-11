package dev.mangaflow.galgame

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

internal enum class GalNativeCore(val runner: GalRunner, val slug: String) {
    KIRI(GalRunner.KIRIKIRI_NATIVE, "kirikiri"), ONS(GalRunner.ONS_NATIVE, "ons");
    val packageName get() = "dev.mangaflow.gal.$slug"
    val asset get() = if (requires16kBuild()) "Kayo-gal-kirikiri-arm64-16k-v2.apk" else "Kayo-gal-$slug-arm64-v1.apk"
    val releaseTag get() = if (requires16kBuild()) "gal-kirikiri-arm64-16k-v2" else "gal-native-v1"
    val activity get() = ComponentName(packageName, "dev.mangaflow.nativegal.SessionActivity")
}

private val nativePageSize by lazy { runCatching { android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE) }.getOrDefault(-1L) }
internal fun GalNativeCore.requires16kBuild() = this == GalNativeCore.KIRI && nativePageSize == 16384L
internal fun GalNativeCore.deviceIssue(): String? {
    if ("arm64-v8a" !in Build.SUPPORTED_ABIS) return "这个组件需要 ARM64 设备。"
    return if (nativePageSize == 4096L || nativePageSize == 16384L) null else "无法确认这个设备的内存页与原生组件兼容。"
}
private val xp3Magic = byteArrayOf(0x58, 0x50, 0x33, 0x0D, 0x0A, 0x20, 0x0A, 0x1A, 0x8B.toByte(), 0x67, 0x01)
private val onsPacked = setOf("nscript.dat", "nscript.___", "nscr_sec.dat", "onscript.nt2", "onscript.nt3")

private suspend fun nativeGame(context: PlatformContext, uri: String, engine: GalEngine): GalNativeCore? {
    val core = when (engine) {
        GalEngine.KIRIKIRI -> GalNativeCore.KIRI
        GalEngine.NSCRIPTER, GalEngine.UNKNOWN -> GalNativeCore.ONS
        else -> return null
    }
    if (core.deviceIssue() != null) return null
    val source = androidGalGameFiles(context, uri)
    val files = source.children().filterNot { it.directory }.groupBy { it.name.lowercase(Locale.ROOT) }
    suspend fun prefix(entry: AndroidGalGameEntry, size: Int): ByteArray = withContext(Dispatchers.IO) {
        source.open(entry).use { input ->
            val bytes = ByteArray(size)
            var used = 0
            while (used < bytes.size) {
                val n = input.read(bytes, used, bytes.size - used)
                if (n <= 0) break
                used += n
            }
            bytes.copyOf(used)
        }
    }
    if (engine == GalEngine.KIRIKIRI) {
        val loose = files["startup.tjs"]?.singleOrNull()
        if (loose != null && prefix(loose, 4).isNotEmpty()) return GalNativeCore.KIRI
        val primary = files["data.xp3"]?.singleOrNull() ?: return null
        val header = prefix(primary, xp3Magic.size + 8)
        if (header.size != xp3Magic.size + 8 || xp3Magic.indices.any { header[it] != xp3Magic[it] }) return null
        val index = java.nio.ByteBuffer.wrap(header, xp3Magic.size, 8).order(java.nio.ByteOrder.LITTLE_ENDIAN).long
        val length = source.size(primary)
        return GalNativeCore.KIRI.takeIf { index >= header.size && (length == null || index <= length - 9L) }
    }
    for (name in listOf("0.txt", "00.txt")) {
        val script = files[name]?.singleOrNull() ?: continue
        // NScripter commands/labels are ASCII even when the dialogue uses GBK or Shift-JIS.
        val head = prefix(script, 64 * 1024).toString(Charsets.ISO_8859_1)
            .removePrefix("\u00ef\u00bb\u00bf").removePrefix("\u00ff\u00fe").replace("\u0000", "")
        if (Regex("(?im)^\\s*\\*(?:define|start)\\b").containsMatchIn(head)) return GalNativeCore.ONS
    }
    return GalNativeCore.ONS.takeIf { onsPacked.any { files[it]?.singleOrNull()?.let { f -> prefix(f, 4).size == 4 } == true } }
}

internal suspend fun inspectGalNativeRunner(context: PlatformContext, folder: GalFolder): GalRunner? =
    withContext(Dispatchers.IO) {
        nativeGame(context, folder.uri, folder.engine)?.takeIf { !it.requires16kBuild() || hasGalNativeCore(context, it) }?.runner
    }

internal fun galKiri16PreparationIssue(context: PlatformContext): String? =
    if (GalNativeCore.KIRI.requires16kBuild() && !hasGalNativeCore(context, GalNativeCore.KIRI))
        "本机使用 16 KiB 内存页，请在作品页准备并安装 16 KiB 吉里吉里组件。" else null

internal suspend fun inspectGalKiri16Preparation(context: PlatformContext, folder: GalFolder): Boolean =
    withContext(Dispatchers.IO) {
        folder.engine == GalEngine.KIRIKIRI && galKiri16PreparationIssue(context) != null &&
            nativeGame(context, folder.uri, folder.engine) == GalNativeCore.KIRI
    }

@Suppress("DEPRECATION")
internal val nativeSigningFlags get() = if (Build.VERSION.SDK_INT >= 28)
    PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

@Suppress("DEPRECATION")
private fun nativeSigners(info: PackageInfo): Set<String> {
    val signers = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
    return signers.orEmpty().map { android.util.Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(it.toByteArray()), android.util.Base64.NO_WRAP) }.toSet()
}

@Suppress("DEPRECATION")
internal fun isKayoGalCore(context: Context, info: PackageInfo?, core: GalNativeCore, archive: File? = null): Boolean {
    if (info == null || info.packageName != core.packageName || core.deviceIssue() != null) return false
    val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    if (code != 1L && (core != GalNativeCore.KIRI || code != 2L) || code == 1L && core.requires16kBuild()) return false
    val own = nativeSigners(context.packageManager.getPackageInfo(context.packageName, nativeSigningFlags))
    if (own.isEmpty() || nativeSigners(info) != own) return false
    if (code == 1L) return true
    val apk = archive ?: info.applicationInfo?.sourceDir?.let(::File) ?: return false
    return verifiedKiri16Elf(apk)
}

/** Check the actual library in a signed version 2 APK. A cached v1, a version label or ZIP
 * alignment alone cannot establish that Android can map the ELF on this kernel. */
private fun verifiedKiri16Elf(apk: File): Boolean = runCatching {
    ZipFile(apk).use { zip ->
        val elf = requireNotNull(zip.getEntry("lib/arm64-v8a/libkrkr2yuri.so"))
        DataInputStream(zip.getInputStream(elf).buffered()).use { input ->
            val header = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
            input.readFully(header.array())
            require(header.getInt(0) == 0x464c457f && header.get(4).toInt() == 2 && header.get(5).toInt() == 1 &&
                header.getShort(16).toInt() == 3 && header.getShort(18).toInt() == 183)
            val start = header.getLong(32)
            val entries = header.getShort(56).toInt() and 0xffff
            require(start in 64L..65536L && entries in 1..512 && header.getShort(54).toInt() == 56 && start + 56L * entries <= elf.size)
            input.readFully(ByteArray((start - 64).toInt()))
            val part = ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN)
            var loads = 0
            repeat(entries) {
                input.readFully(part.array())
                if (part.getInt(0) == 1) {
                    val offset = part.getLong(8)
                    val address = part.getLong(16)
                    val length = part.getLong(32)
                    val alignment = part.getLong(48)
                    require(alignment >= 16384 && (alignment and (alignment - 1)) == 0L && address >= 0 &&
                        length in 0..elf.size && offset in 0..(elf.size - length) && part.getLong(40) >= length &&
                        offset % alignment == address % alignment)
                    loads++
                }
            }
            require(loads > 0)
        }
    }
    true
}.getOrDefault(false)

internal fun hasGalNativeCore(context: Context, core: GalNativeCore): Boolean = try {
    val pm = context.packageManager
    val info = pm.getPackageInfo(core.packageName, nativeSigningFlags)
    val activity = pm.getActivityInfo(core.activity, 0)
    isKayoGalCore(context, info, core) && activity.exported && activity.enabled &&
        activity.permission == "dev.mangaflow.permission.GAL_NATIVE"
} catch (_: PackageManager.NameNotFoundException) { false }

internal suspend fun launchGalNative(context: PlatformContext, game: GalGame, runner: GalRunner): GalLaunchResult =
    withContext(Dispatchers.IO) {
        val core = GalNativeCore.entries.firstOrNull { it.runner == runner }
        val folder = game.folderUri
        if (core == null || folder == null)
            return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "当前设备或安装不适用这个 ARM64 核心。")
        core.deviceIssue()?.let { return@withContext GalLaunchResult(GalLaunchStatus.RUNNER_MISSING, it) }
        if (nativeGame(context, folder, game.engine) != core)
            return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "未在这个安装的根目录找到核心可读的启动脚本或主封包。")
        val app = context.applicationContext
        val installed = hasGalNativeCore(app, core)
        val token = GalNativeProvider.offer(app, core, game.id, folder)
        val uri = Uri.Builder().scheme("content").authority(app.packageName + ".gal.native").appendPath(token).build()
        val intent = if (installed) Intent("dev.mangaflow.gal.PLAY").setComponent(core.activity).setData(uri)
        else Intent(context, GalNativeInstallActivity::class.java).putExtra("core", core.slug)
            .putExtra("gameTitle", game.title).setData(uri)
        // An Application context needs NEW_TASK. That would give the companion an independent task.
        // Resolve Kayo's foreground activity, whose normal startActivity keeps the game on its back stack.
        val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext?.takeUnless { base -> base === it } }.filterIsInstance<android.app.Activity>().firstOrNull()
            ?: return@withContext GalLaunchResult(GalLaunchStatus.FAILED, "请返回 Kayo 游戏库再启动。")
        withContext(Dispatchers.Main.immediate) { activity.startActivity(intent) }
        if (installed) GalLaunchResult(GalLaunchStatus.OPENING, "正在准备这部游戏，等待原生核心绘制。")
        else GalLaunchResult(GalLaunchStatus.OPENING, "正在打开 Kayo 原生组件安装页。")
    }

internal fun nativeSaveFile(context: Context, core: GalNativeCore, gameId: String, edition: String): File {
    val id = MessageDigest.getInstance("SHA-256").digest((core.slug + "\u0000" + gameId + "\u0000" + edition).toByteArray())
        .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
    return File(File(context.noBackupFilesDir, "gal-native-saves").apply { mkdirs() }, "$id.zip")
}

internal suspend fun snapshotGalNativeSaves(context: PlatformContext, game: GalGame) = withContext(Dispatchers.IO) {
    val folder = game.folderUri ?: return@withContext
    synchronized(GalNativeProvider.mutation) {
        GalNativeCore.entries.forEach { core ->
            check(!GalNativeProvider.ownsGame(context, core, game.id)) { "请先退出游戏，等待原生组件交回存档。" }
            val edition = GalNativeProvider.lastEdition(context, core, game.id, folder) ?: return@forEach
            val file = nativeSaveFile(context, core, game.id, edition)
            if (file.isFile) replaceNativeCopy(file, File(file.path + ".before-switch"))
        }
    }
}

private fun replaceNativeCopy(source: File, target: File) {
    val stage = File.createTempFile("save-copy-", ".part", target.parentFile)
    try {
        source.inputStream().use { input -> stage.outputStream().use { out -> input.copyTo(out); out.fd.sync() } }
        android.system.Os.rename(stage.path, target.path)
    } finally { stage.delete() }
}

/** Both backup and restore select the last verified installation at this exact path. An active
 * companion owns its private copy until its acknowledged write-back and finish retire the token. */
internal suspend fun nativeSnapshotState(context: Context, game: GalGame, core: GalNativeCore): Pair<Boolean, Boolean> =
    withContext(Dispatchers.IO) {
        synchronized(GalNativeProvider.mutation) {
            val edition = game.folderUri?.let { GalNativeProvider.lastEdition(context, core, game.id, it) }
            val exists = edition?.let { File(nativeSaveFile(context, core, game.id, it).path + ".before-switch").isFile } == true
            exists to !GalNativeProvider.ownsGame(context, core, game.id)
        }
    }

internal suspend fun restoreNativeSnapshot(context: Context, game: GalGame, core: GalNativeCore) = withContext(Dispatchers.IO) {
    val path = game.folderUri ?: error("当前作品没有安装目录。")
    val observed = GalNativeProvider.readEdition(context, core, path)
    synchronized(GalNativeProvider.mutation) {
        check(!GalNativeProvider.ownsGame(context, core, game.id)) { "请先退出本作品，等待核心交回存档。" }
        val edition = GalNativeProvider.lastEdition(context, core, game.id, path)
        check(edition == observed) { "安装文件与快照对应的发行版本不同，已保留原快照。" }
        val active = nativeSaveFile(context, core, game.id, observed)
        val prior = File(active.path + ".before-switch")
        check(prior.isFile && active.isFile) { "没有这个版本和核心的切换前快照。" }
        replaceNativeCopy(active, File(active.path + ".before-restore"))
        replaceNativeCopy(prior, active)
    }
}
