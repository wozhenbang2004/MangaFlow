package dev.mangaflow.platform.storage

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import java.io.File
import java.net.URI
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.BasicFileAttributes
import java.util.Properties
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The launcher holds a shared writer lease until shutdown. Migration takes the same lease exclusively. */
class DesktopStorageLocation private constructor(
    val directory: File,
    private val control: Path,
    private val runningLease: FileChannel,
    private val openLock: FileLock,
    initial: Properties,
) : StorageLocationController, AutoCloseable {
    private val edits = Mutex()
    private val mutableStatus = MutableStateFlow(initial.asLocationStatus(directory))
    override val status: StateFlow<StorageLocationStatus> = mutableStatus.asStateFlow()

    override suspend fun schedule(parentFolderUri: String) = edit { doc ->
        val source = directory.toPath().toRealPath()
        val parent = Path.of(URI(parentFolderUri)).toRealPath()
        require(Files.isDirectory(parent) && Files.isWritable(parent)) { "所选文件夹不可写，请更换位置。" }
        val destination = parent.resolve("MangaFlow")
        checkDisjoint(source, destination, control)
        val previous = doc.plan()
        if (previous == null || previous.source != source || previous.destination != destination) {
            require(!Files.exists(destination, NOFOLLOW_LINKS)) { "所选位置已有 MangaFlow 文件夹，请选择另一个位置，避免合并旧数据。" }
            doc.setProperty("moveId", UUID.randomUUID().toString())
            doc.setProperty("moveSource", source.toString())
            doc.setProperty("moveDestination", destination.toString())
        }
        doc.remove("moveIssue")
    }

    override suspend fun cancel() = edit { it.clearPlan() }

    private suspend fun edit(transform: (Properties) -> Unit) = edits.withLock {
        withContext(Dispatchers.IO) {
            FileChannel.open(control.resolve("settings.lock"), CREATE, WRITE).use { channel ->
                channel.lock().use {
                    val doc = readSettings(control)
                    check(doc.active(control.parent) == directory.toPath()) { "存储位置已变更，请重新打开 Kayo。" }
                    transform(doc)
                    saveSettings(control, doc)
                    mutableStatus.value = doc.asLocationStatus(directory)
                }
            }
        }
    }

    override fun close() {
        try { openLock.close() } finally { runningLease.close() }
    }

    companion object {
        fun open(localAppData: File): DesktopStorageLocation {
            val home = Files.createDirectories(localAppData.toPath()).toRealPath()
            val control = Files.createDirectories(home.resolve("MangaFlow-location")).toRealPath()
            check(control == home.resolve("MangaFlow-location")) { "存储位置配置目录不能指向其他位置。" }
            val channel = FileChannel.open(control.resolve("runtime.lock"), CREATE, READ, WRITE)
            try {
                var startupIssue: String? = null
                if (readSettings(control).eligiblePlan() != null) {
                    channel.tryLock()?.use {
                        val doc = readSettings(control)
                        val move = doc.eligiblePlan() ?: return@use
                        try {
                            val active = doc.active(home)
                            check(active == move.source || active == move.destination) { "原目录已经变化，请重新选择位置。" }
                            if (active == move.source) migrate(move, control)
                            doc.setProperty("active", move.destination.toString())
                            doc.clearPlan()
                            saveSettings(control, doc)
                        } catch (failure: Exception) {
                            // Keep the original choice if a copy, verification, or commit failed.
                            val previous = readSettings(control)
                            if (previous.active(home) != move.destination) {
                                val issue = (failure.message ?: "迁移未完成，请重新选择位置。").take(300)
                                startupIssue = issue
                                previous.setProperty("moveIssue", issue)
                                runCatching { saveSettings(control, previous) }
                            }
                        }
                    }
                }
                val lease = channel.lock(0, Long.MAX_VALUE, true)
                val doc = readSettings(control)
                if (!doc.containsKey("moveIssue") && doc.containsKey("moveId")) {
                    startupIssue?.let { doc.setProperty("moveIssue", it) }
                }
                val active = doc.active(home)
                if (!doc.containsKey("active")) Files.createDirectories(active)
                check(Files.isDirectory(active) && active.toRealPath() == active) { "当前 Kayo 存储位置不可用：$active" }
                return DesktopStorageLocation(active.toFile(), control, channel, lease, doc)
            } catch (failure: Throwable) {
                channel.close()
                throw failure
            }
        }
    }
}

private data class StorageMove(val id: String, val source: Path, val destination: Path)

private const val MOVE_RECEIPT = ".kayo-storage-move"

private fun Properties.active(home: Path): Path =
    getProperty("active")?.let { Path.of(it) } ?: home.resolve("MangaFlow")

private fun Properties.plan(): StorageMove? {
    val id = getProperty("moveId") ?: return null
    require(UUID.fromString(id).toString() == id) { "存储迁移计划无效。" }
    return StorageMove(id, Path.of(getProperty("moveSource")), Path.of(getProperty("moveDestination")))
}

private fun Properties.eligiblePlan(): StorageMove? = if (containsKey("moveIssue")) null else plan()

private fun Properties.asLocationStatus(current: File) =
    StorageLocationStatus(current.path, getProperty("moveDestination"), getProperty("moveIssue"))

private fun Properties.clearPlan() {
    for (key in listOf("moveId", "moveSource", "moveDestination", "moveIssue")) remove(key)
}

private fun readSettings(control: Path): Properties = Properties().apply {
    val file = control.resolve("location.properties")
    if (Files.exists(file, NOFOLLOW_LINKS)) Files.newInputStream(file, NOFOLLOW_LINKS).use(::load)
}

private fun saveSettings(control: Path, state: Properties) {
    val scratch = Files.createTempFile(control, "location-", ".tmp")
    try {
        Files.newOutputStream(scratch).use { state.store(it, null) }
        FileChannel.open(scratch, WRITE).use { it.force(true) }
        Files.move(scratch, control.resolve("location.properties"), ATOMIC_MOVE, REPLACE_EXISTING)
    } finally { Files.deleteIfExists(scratch) }
}

private fun checkDisjoint(source: Path, target: Path, control: Path) {
    require(!target.startsWith(source) && !source.startsWith(target) &&
        !target.startsWith(control) && !control.startsWith(target)) {
        "新目录与当前数据或配置目录重叠，请选择其他位置。"
    }
}

private fun migrate(move: StorageMove, control: Path) {
    val source = move.source
    val target = move.destination
    checkDisjoint(source, target, control)
    check(Files.isDirectory(source) && source.toRealPath() == source) { "找不到原存储目录。" }
    val parent = target.parent
    check(Files.isDirectory(parent) && parent.toRealPath() == parent) { "找不到新目录所在的磁盘或文件夹。" }
    val published = Files.exists(target, NOFOLLOW_LINKS)
    val stage = if (published) target else parent.resolve(".MangaFlow-copy-${move.id}")
    if (!published && !Files.exists(stage, NOFOLLOW_LINKS)) {
        Files.createDirectory(stage)
        val previousAcl = Files.getFileAttributeView(source, AclFileAttributeView::class.java, NOFOLLOW_LINKS)
        val nextAcl = Files.getFileAttributeView(stage, AclFileAttributeView::class.java, NOFOLLOW_LINKS)
        if (previousAcl != null && nextAcl != null) nextAcl.acl = previousAcl.acl
        Files.writeString(stage.resolve(MOVE_RECEIPT), move.id)
    }
    check(Files.isDirectory(stage, NOFOLLOW_LINKS) && stage.toRealPath() == stage &&
        Files.isRegularFile(stage.resolve(MOVE_RECEIPT), NOFOLLOW_LINKS) &&
        Files.readString(stage.resolve(MOVE_RECEIPT)) == move.id) {
        "目标目录已被占用，请选择新位置。"
    }
    if (!published) {
        var bytes = 0L
        visitDataTree(source, onFile = { file, attrs ->
            val stagedLength = stage.resolve(source.relativize(file)).let {
                if (Files.isRegularFile(it, NOFOLLOW_LINKS)) Files.size(it) else 0L
            }
            bytes = Math.addExact(bytes, (attrs.size() - stagedLength).coerceAtLeast(0))
        })
        check(Files.getFileStore(stage).usableSpace >= bytes) { "目标磁盘剩余空间不足。" }
    }
    var expected = 0L
    visitDataTree(source, onDirectory = { directory ->
        expected++
        val copy = stage.resolve(source.relativize(directory))
        if (!published && !Files.exists(copy, NOFOLLOW_LINKS)) Files.createDirectory(copy)
        check(Files.isDirectory(copy, NOFOLLOW_LINKS) && copy.toRealPath() == copy) { "迁移目录结构无法验证。" }
    }, onFile = { file, _ ->
        expected++
        val relative = source.relativize(file)
        val copy = stage.resolve(relative)
        check(!Files.exists(copy, NOFOLLOW_LINKS) ||
            Files.isRegularFile(copy, NOFOLLOW_LINKS) && copy.toRealPath() == copy) { "迁移文件结构无法验证。" }
        val relocated = relocateOwnedReferences(file, relative, source, target)
        fun matches(): Boolean = Files.isRegularFile(copy, NOFOLLOW_LINKS) &&
            if (relocated == null) Files.mismatch(file, copy) == -1L
            else Files.size(copy) == relocated.size.toLong() && Files.readAllBytes(copy).contentEquals(relocated)
        if (!published && !matches()) {
            if (relocated == null) Files.copy(file, copy, COPY_ATTRIBUTES, REPLACE_EXISTING, NOFOLLOW_LINKS)
            else Files.write(copy, relocated)
        }
        check(matches()) { "迁移副本校验失败：$relative" }
    })
    var observed = 0L
    visitDataTree(stage, onDirectory = { observed++ }, onFile = { _, _ -> observed++ })
    check(observed == expected) { "目标副本与原目录内容不符，请选择新位置后重新迁移。" }
    if (!published) Files.move(stage, target, ATOMIC_MOVE)
}

private fun visitDataTree(
    root: Path,
    onDirectory: (Path) -> Unit = {},
    onFile: (Path, BasicFileAttributes) -> Unit,
) {
    Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
            check(dir.toRealPath() == dir) { "数据目录含指向其他位置的链接：${root.relativize(dir)}" }
            onDirectory(dir)
            return FileVisitResult.CONTINUE
        }

        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
            check(attrs.isRegularFile && file.toRealPath() == file) { "数据目录含链接或特殊文件：${root.relativize(file)}" }
            if (file != root.resolve(MOVE_RECEIPT)) onFile(file, attrs)
            return FileVisitResult.CONTINUE
        }
    })
}

/** Relocate known absolute references to owned files. User-supplied external paths stay as selected. */
private fun relocateOwnedReferences(file: Path, relative: Path, source: Path, target: Path): ByteArray? {
    val name = relative.fileName.toString().removeSuffix(".bak")
    val top = relative.getName(0).toString()
    val preferences = relative.nameCount == 2 && top == "preferences"
    val wallpaper = preferences && name == "mangaflow_wallpaper.json"
    val galgame = preferences && name == "galgame_library_v1.json"
    val galDownloads = preferences && name == "galgame_download_receipts_v1.json"
    val library = preferences && name == "mangaflow_library.json"
    val chapter = relative.nameCount == 3 && top == "chapter-downloads" && name == "manifest.json"
    if (!wallpaper && !galgame && !galDownloads && !library && !chapter) return null
    if (Files.size(file) > 32L * 1024 * 1024) return null
    val doc = runCatching { JSONObject(Files.readString(file)) }.getOrNull() ?: return null
    var changed = false
    fun remap(entry: JSONObject, key: String) {
        val value = entry.opt(key) as? String ?: return
        val uri = value.startsWith("file:", ignoreCase = true)
        val path = runCatching { if (uri) Path.of(URI(value)) else Path.of(value) }.getOrNull() ?: return
        if (!path.isAbsolute) return
        val original = path.normalize()
        if (!original.startsWith(source)) return
        val relativePath = source.relativize(original)
        if (relativePath.toString().isEmpty()) return
        val new = target.resolve(relativePath)
        entry.put(key, if (uri) new.toUri().toString() else new.toString())
        changed = true
    }
    if (chapter) {
        doc.optJSONObject("manga")?.let { remap(it, "coverUrl") }
        doc.optJSONArray("pages")?.let { rows ->
            for (index in 0 until rows.length()) rows.optJSONObject(index)?.let { remap(it, "url") }
        }
        return doc.toString().encodeToByteArray().takeIf { changed }
    }
    val values = doc.optJSONObject("values") ?: return null
    fun remapRows(field: String, change: (JSONObject) -> Unit) {
        val entry = values.optJSONObject(field) ?: return
        val rows = runCatching { JSONArray(entry.optString("value", "[]")) }.getOrNull() ?: return
        for (index in 0 until rows.length()) rows.optJSONObject(index)?.let(change)
        entry.put("value", rows.toString())
    }
    if (wallpaper) {
        for (key in listOf("path", "poster")) values.optJSONObject(key)?.let { remap(it, "value") }
        remapRows("items") { row ->
            remap(row, "path")
            remap(row, "poster")
        }
    } else if (galgame) {
        remapRows("games") { row ->
            for (key in listOf("folder", "cover", "artwork", "saveFolder", "localeLauncher", "pspDocument")) remap(row, key)
        }
    } else if (galDownloads) {
        remapRows("files") { remap(it, "location") }
    } else if (library) {
        remapRows("favorites") { remap(it, "coverUrl") }
        remapRows("history") { row -> row.optJSONObject("manga")?.let { remap(it, "coverUrl") } }
    }
    return doc.toString().encodeToByteArray().takeIf { changed }
}
