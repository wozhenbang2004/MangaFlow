package dev.mangaflow.galgame

import android.system.Os
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipFile

internal data class GalWebAsset(val bytes: Long, val sha256: String, val mime: String)
internal data class GalWebCoreVersion(
    val commit: String,
    val date: String,
    val source: String,
    val assets: Map<String, GalWebAsset>,
    val downloadBytes: Long,
    val archiveId: Long? = null,
    val archiveSha256: String? = null,
)

private const val KIRIKIRI_SOURCE = "https://github.com/krkrsdl2/krkrsdl2"
private const val DEMO_SOURCE = "https://github.com/krkrsdl2/krkrsdl2-web-demo"

// Keep previous pins in this catalogue. A stored preference or server response cannot add executable assets.
// Upstream calls its rolling tag “latest”. The GitHub release is 379508925, its Web ZIP is asset 537439544.
internal val galWebCoreVersions = listOf(
    GalWebCoreVersion(
        commit = "bf207f27d683834d35146736ec8d83d397ec75a2", date = "2026-08-31", source = KIRIKIRI_SOURCE,
        assets = mapOf(
            "index.html" to GalWebAsset(23522L, "56c7015ef88293b788ba00a0d0db56ec3f5fdf9ba55c3575884557fe5dce042f", "text/html"),
            "krkrsdl2.js" to GalWebAsset(5558750L, "1dad576c7ee2a9c15b4e58514d84eb124515e237676c2035298ccfdbaa5794c1", "application/javascript"),
            "krkrsdl2.wasm" to GalWebAsset(11023680L, "806c60dee4cca5fcbb6cf16680a245f1b32a6172156ec2cd756f2c610226d6f2", "application/wasm"),
        ),
        downloadBytes = 3617006L, archiveId = 537439544L,
        archiveSha256 = "99026b1b05145157ff133c77c601d9660533fc1400579ce138d97174da70edf8",
    ),
    // Official Web demo deployment. Fetch only its loader and engine, never its sample data.xp3.
    GalWebCoreVersion(
        commit = "20685f9b0d2b4db02156da068303002cd077daae", date = "2022-10-16", source = DEMO_SOURCE,
        assets = mapOf(
            "index.html" to GalWebAsset(25964L, "e613f2cf76b4b6ab3755fb237fbb84b525b9e008947b3e497eeffa8602d43306", "text/html"),
            "krkrsdl2.js" to GalWebAsset(253256L, "512de61b38fbaa19911afd29e64f1e8765b38b813816d804b1eb33c3ea010f24", "application/javascript"),
            "krkrsdl2.wasm" to GalWebAsset(4921390L, "ac1f6a1afa10d1f1784e69d15c2e2d3fdca81713dccb6aad99b33d120f00d35d", "application/wasm"),
        ),
        downloadBytes = 5200610L,
    ),
)

internal data class GalInstalledWebCore(val version: GalWebCoreVersion, val directory: File) {
    val assets: Map<String, GalWebAsset> get() = version.assets
}

internal data class GalWebCoreState(
    val active: GalInstalledWebCore?,
    val verified: Map<String, GalInstalledWebCore>,
    val previous: String?,
    val requested: String?,
    val revision: Long,
) {
    val installed: Set<String> get() = verified.keys
}

private val publication = Mutex()
private val preparation = galWebCoreVersions.associate { it.commit to Mutex() }

private fun webRoot(context: PlatformContext) = File(context.noBackupFilesDir, "galgame-web-cores")

private data class WebSelection(val active: String? = null, val previous: String? = null, val revision: Long = 0)

private fun readSelection(context: PlatformContext): WebSelection {
    val file = File(webRoot(context), "selection")
    if (!file.isFile || file.length() !in 1L..160L) return WebSelection()
    val lines = file.readLines(Charsets.US_ASCII)
    if (lines.size != 3) return WebSelection()
    return WebSelection(lines[1].ifEmpty { null }, lines[2].ifEmpty { null },
        lines[0].toLongOrNull()?.takeIf { it >= 0 } ?: return WebSelection())
}

// Publication is the only writer. A failed write/rename leaves the old on-disk selection intact.
private fun publishSelection(context: PlatformContext, active: String, previous: String?, revision: Long) {
    val root = webRoot(context)
    check(root.isDirectory || root.mkdirs() || root.isDirectory) { "无法保存核心设置。" }
    val staging = File(root, ".selection.incoming")
    try {
        FileOutputStream(staging).use { output ->
            output.write("$revision\n$active\n${previous.orEmpty()}\n".toByteArray(Charsets.US_ASCII))
            output.fd.sync()
        }
        Os.rename(staging.path, File(root, "selection").path)
    } finally {
        staging.delete()
    }
}

private fun previousAppDirectory(context: PlatformContext) =
    File(context.filesDir, "galgame-runtime/krkrsdl2-web-99026b1b0514")

private fun candidates(context: PlatformContext, version: GalWebCoreVersion): List<File> = buildList {
    val root = webRoot(context)
    add(File(root, version.commit))
    add(File(root, version.commit + "-repair"))
    // Recognise the fully pinned installation made before version selection existed.
    if (version.archiveId == 537439544L) {
        add(previousAppDirectory(context))
    }
}

private fun hasCorrectLengths(dir: File, version: GalWebCoreVersion) = dir.isDirectory &&
    version.assets.all { (name, asset) -> File(dir, name).let { it.isFile && it.length() == asset.bytes } }

internal fun isGalgameWebCoreInstalled(context: PlatformContext): Boolean =
    galWebCoreVersions.any { version -> candidates(context, version).any { hasCorrectLengths(it, version) } }

private suspend fun verifiedVersion(
    context: PlatformContext, version: GalWebCoreVersion, dirs: List<File> = candidates(context, version),
): GalInstalledWebCore? {
    for (dir in dirs) {
        if (!hasCorrectLengths(dir, version)) continue
        val verified = try {
            version.assets.all { (name, asset) ->
                File(dir, name).inputStream().buffered().use { galCoreSha256(it) } == asset.sha256
            }
        } catch (_: IOException) {
            false
        }
        if (verified) return GalInstalledWebCore(version, dir)
    }
    return null
}

private suspend fun inspectInstalled(context: PlatformContext): GalWebCoreState {
    val choice = readSelection(context)
    val items = galWebCoreVersions.mapNotNull { verifiedVersion(context, it) }.associateBy { it.version.commit }
    val active = choice.active?.let(items::get) ?: choice.previous?.let(items::get)
        ?: items.values.firstOrNull { it.directory == previousAppDirectory(context) }
        ?: verifiedPreVersionedInstall(context)
    return GalWebCoreState(active, items, choice.previous, choice.active, choice.revision)
}

internal suspend fun galWebCoreState(context: PlatformContext): GalWebCoreState = withContext(Dispatchers.IO) {
    publication.withLock { inspectInstalled(context) }
}

private suspend fun verifiedPreVersionedInstall(context: PlatformContext): GalInstalledWebCore? {
    val legacy = galWebCoreVersions.single { it.archiveId == 537439544L }
    return verifiedVersion(context, legacy, listOf(previousAppDirectory(context)))
}

private suspend fun selectedCore(context: PlatformContext): GalInstalledWebCore? {
    val choice = readSelection(context)
    val order = listOfNotNull(choice.active, choice.previous).distinct()
    for (id in order) {
        val version = galWebCoreVersions.find { it.commit == id } ?: continue
        verifiedVersion(context, version)?.let { return it }
    }
    return verifiedPreVersionedInstall(context)
}

internal suspend fun <T> withVerifiedGalWebCore(
    context: PlatformContext, acquire: suspend (GalInstalledWebCore) -> T,
): T = publication.withLock {
    // Register the game's save lease before a simultaneous switch can publish another version.
    val core = withContext(Dispatchers.IO) {
        val version = checkNotNull(selectedCore(context)) { "请先准备并校验吉里吉里核心。" }
        val choice = readSelection(context)
        if (choice.active != null && choice.active != version.version.commit) {
            // A corrupted/removed active version must cross the same save boundary as a manual rollback.
            prepareInstalledGalWebCoreSwitch(context)
            currentCoroutineContext().ensureActive()
            publishSelection(context, version.version.commit, choice.active, choice.revision + 1)
        }
        version
    }
    acquire(core)
}

/** Retain the returned immutable directory and its manifest for every request in a session. */
internal suspend fun verifiedGalWebCore(context: PlatformContext): GalInstalledWebCore? = withContext(Dispatchers.IO) {
    publication.withLock { selectedCore(context) }
}

internal suspend fun galWebCoreVerified(context: PlatformContext): Boolean = verifiedGalWebCore(context) != null

internal suspend fun selectGalWebCore(
    context: PlatformContext, version: GalWebCoreVersion, expectedRevision: Long, progress: (Float?) -> Unit,
): GalWebCoreState = withContext(Dispatchers.IO) {
    check(galWebCoreVersions.any { it === version }) { "未登记的运行核心版本。" }
    preparation.getValue(version.commit).withLock {
        if (verifiedVersion(context, version) == null) prepareWebVersion(context, version, progress)
    }
    publication.withLock {
        val state = inspectInstalled(context)
        val next = checkNotNull(state.verified[version.commit]) { "核心未通过本机校验，请重新准备。" }
        if (state.requested != version.commit) {
            check(state.revision == expectedRevision) { "其他窗口已切换核心。已校验的版本保留在本机。" }
            // Newly staged files are visible on disk, but are never read by a running WebView.
            // The previous selection (or pre-versioned installation) owns the save handoff.
            val old = state.active?.version
            val previous = old?.commit?.takeIf { it != version.commit && it in state.installed }
                ?: state.previous?.takeIf { it != version.commit && it in state.installed }
            val lastSelected = state.requested ?: old?.commit
            if (lastSelected != null && lastSelected != version.commit) prepareInstalledGalWebCoreSwitch(context)
            currentCoroutineContext().ensureActive()
            publishSelection(context, version.commit, previous, state.revision + 1)
            state.copy(active = next, previous = previous, requested = version.commit,
                revision = state.revision + 1)
        } else state
    }
}

private suspend fun prepareWebVersion(
    context: PlatformContext, version: GalWebCoreVersion, progress: (Float?) -> Unit,
) {
    val root = webRoot(context)
    check(root.isDirectory || root.mkdirs() || root.isDirectory) { "无法创建核心目录。" }
    // Each commit has its own lock. A previous process may have left an unpublished staging tree.
    val staging = File(root, ".${version.commit}.incoming")
    if (staging.exists()) check(staging.deleteRecursively()) { "无法清理未完成的核心下载。" }
    check(staging.mkdir()) { "无法创建核心暂存目录。" }
    try {
        val archiveId = version.archiveId
        if (archiveId != null) {
            val archive = verifiedGalUpstreamArchive(context,
                "https://api.github.com/repos/krkrsdl2/krkrsdl2/releases/assets/$archiveId",
                requireNotNull(version.archiveSha256), version.downloadBytes, progress)
            ZipFile(archive).use { zip ->
                val entries = zip.entries().asSequence().toList()
                check(entries.size == version.assets.size &&
                    entries.map { it.name }.toSet() == version.assets.keys) { "核心压缩包与登记清单不符。" }
                entries.forEach { entry ->
                    val asset = version.assets.getValue(entry.name)
                    check(!entry.isDirectory && entry.size == asset.bytes) { "核心文件大小与清单不符。" }
                    zip.getInputStream(entry).use { copyWebAsset(it, File(staging, entry.name), asset) }
                }
            }
        } else {
            var completed = 0L
            for ((name, asset) in version.assets) {
                val blob = verifiedGalUpstreamArchive(context,
                    "https://raw.githubusercontent.com/krkrsdl2/krkrsdl2-web-demo/${version.commit}/$name",
                    asset.sha256, asset.bytes) { part ->
                        progress(part?.let { (completed + it * asset.bytes) / version.downloadBytes })
                    }
                blob.inputStream().buffered().use { copyWebAsset(it, File(staging, name), asset) }
                completed += asset.bytes
            }
        }
        currentCoroutineContext().ensureActive()
        val destinations = candidates(context, version).take(2)
        val target = destinations.firstOrNull { !it.exists() } ?: destinations.first()
        // Both install slots already failed full verification before repair. Never remove a valid previous version.
        if (target.exists()) check(target.deleteRecursively()) { "无法修复损坏的核心文件。" }
        Os.rename(staging.path, target.path)
    } finally {
        if (staging.exists()) staging.deleteRecursively()
    }
}

private suspend fun copyWebAsset(source: java.io.InputStream, destination: File, asset: GalWebAsset) {
    val buffer = ByteArray(64 * 1024)
    var received = 0L
    FileOutputStream(destination).use { output ->
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = source.read(buffer)
            if (count < 0) break
            received += count
            check(received <= asset.bytes) { "核心文件超出清单中的大小。" }
            output.write(buffer, 0, count)
        }
        output.fd.sync()
    }
    check(received == asset.bytes && destination.inputStream().buffered().use { galCoreSha256(it) } == asset.sha256) {
        "核心文件未通过 SHA-256 校验。"
    }
}
