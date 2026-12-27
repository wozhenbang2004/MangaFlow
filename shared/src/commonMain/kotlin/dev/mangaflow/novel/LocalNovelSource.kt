package dev.mangaflow.novel

import dev.mangaflow.anime.cloud.DriveBook
import dev.mangaflow.anime.cloud.DriveBookFailure
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.sha256File
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.filesDir
import dev.mangaflow.storage.documentDisplayName
import dev.mangaflow.storage.documentMimeType
import dev.mangaflow.storage.openDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.toByteString
import okio.FileSystem
import okio.SYSTEM

private val localBookId = Regex("[a-f0-9]{64}")
private val localChapterId = Regex("c[1-9][0-9]{0,4}")
private val localImageName = Regex("i[1-9][0-9]{0,4}\\.(?:png|jpg|gif|webp|avif|bmp)")

private const val INDEX_LIMIT = 4 * 1024 * 1024
private const val CHAPTER_LIMIT = 25 * 1024 * 1024
private const val INCOMPATIBLE = "原件与已有目录或阅读位置不一致，已保留现有副本和阅读记录。"
private const val CONTENT_STAMP = ".contents-v2"
private val localPublication = Mutex()

private fun ByteArray.contentDigest() = sha256(this).toByteString().hex()

// A fixed-size receipt for the exact generated files. Source bytes alone
// cannot establish whether all extracted chapters and images are intact.
private fun contentStamp(bookId: String, files: Map<String, String>): String = buildString {
    appendLine(bookId)
    for (name in files.keys.sorted()) append(name).append(' ').appendLine(files.getValue(name))
}.encodeToByteArray().contentDigest()

private fun String.localChapterFile() = endsWith(".json") && localChapterId.matches(removeSuffix(".json"))

internal data class LocalNovelCopy(
    val id: String, val bytes: Long, val book: NovelBook?, val format: String?, val chapters: Int?,
)

internal data class LocalNovelImport(val book: NovelBook, val reused: Boolean, val repaired: Boolean)

/** Temporary input grants. Neither the picker URI nor the provider registration is
 * part of a library record, a retry receipt or the identity of an imported copy. */
internal sealed interface NovelOriginal {
    class Document(val uri: String) : NovelOriginal
    class Drive(val book: DriveBook) : NovelOriginal

    fun requireCurrent() {
        if (this is Drive && !book.isCurrent())
            throw DriveBookFailure("网盘账号或线路已变化，请重新选择原件。")
    }
}

// Version 1 stored cN as both id and locator. Carry the layout with cursors
// through portable backups, where the book index itself is intentionally absent.
private fun chapterLocator(id: String, layout: Int) = if (layout == 1) id else "local2/$id"

/** Portable positions have no local index to consult. Validate only the native identity
 * and layout recorded in the backup. A device can still import the original later. */
internal fun requireLocalNovelBookId(id: String) {
    require(localBookId.matches(id)) { INCOMPATIBLE }
}

internal fun localNovelBackupLayout(volume: String, chapter: NovelChapter): Int {
    require(volume == "local" && localChapterId.matches(chapter.id) && !chapter.locked &&
        chapter.id.drop(1).toInt() <= 10_000) { INCOMPATIBLE }
    return when (chapter.locator) {
        chapterLocator(chapter.id, 1) -> 1
        chapterLocator(chapter.id, 2) -> 2
        else -> error(INCOMPATIBLE)
    }
}

// Backups contain cursors but no files. On a second device the same original
// may already have been imported with a different chapter layout.
internal fun NovelLibraryState.requireLocalPositions(
    key: NovelBookKey, matches: (index: Int, chapter: NovelChapter, block: Int) -> Boolean,
) {
    fun verify(volume: String, chapter: NovelChapter, block: Int) {
        require(volume == "local" && localChapterId.matches(chapter.id) && block >= 0 &&
            matches(chapter.id.drop(1).toInt() - 1, chapter, block)) { INCOMPATIBLE }
    }
    progress.forEach { if (it.book.key == key) verify(it.volumeId, it.chapter, it.blockIndex) }
    chapterProgress.forEach { if (it.book.key == key) verify(it.volumeId, it.chapter, it.blockIndex) }
    bookmarks.forEach { if (it.book.key == key) verify(it.volumeId, it.chapter, it.blockIndex) }
}

private data class LocalChapterIndex(
    val id: String, val length: Long, val modified: Long, val count: Int, val layout: Int,
)

internal fun StorageFile.localFileSize(): Long? {
    val info = FileSystem.SYSTEM.metadataOrNull(nativePath) ?: return null
    check(info.isRegularFile && info.symlinkTarget == null) { "本地小说文件类型异常。" }
    return info.size ?: error("无法读取本地小说文件大小。")
}

private fun JSONObject.layout(): Int {
    require(getInt("version") == 1) { "本地小说记录版本不受支持。" }
    val layout = if (has("layout")) getInt("layout") else 1
    require(layout in 1..2) { "本地小说排版版本不受支持。" }
    return layout
}

internal class LocalNovelSource(context: PlatformContext) : NovelSource {
    override val id = "local_novel"
    override val label = "本地小说"
    override val canSearch = false
    private val app = applicationContext(context)
    private val root = StorageFile(app.filesDir, "local-novels")
    private val lastIndex = MutableStateFlow<LocalChapterIndex?>(null)

    override suspend fun search(query: String, page: Int): NovelPage = NovelPage()

    suspend fun displayName(input: NovelOriginal): String = withContext(Dispatchers.IO) {
        when (input) {
            is NovelOriginal.Document -> documentDisplayName(app, input.uri).substringAfterLast('/').substringAfterLast('\\')
            is NovelOriginal.Drive -> {
                input.requireCurrent()
                val name = input.book.name
                if (name.isBlank() || name.length > 512 || name.any {
                    it == '/' || it == '\\' || it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069'
                }) throw DriveBookFailure("网盘文件名异常，请重命名后重新选择。")
                name
            }
        }
    }

    suspend fun importDocument(
        input: NovelOriginal, name: String, expectedId: String?, imported: Set<String>,
        snapshot: () -> NovelLibraryState, onPublished: (LocalNovelImport?) -> Unit, onDriveCopied: suspend () -> Unit,
    ): Unit = withContext(Dispatchers.IO) {
        val extension = when (name.substringAfterLast('.', "").lowercase()) {
            "epub" -> "epub"
            "txt" -> "txt"
            else -> {
                if (input !is NovelOriginal.Document) throw DriveBookFailure("请选择 TXT 或 EPUB 小说。")
                when (documentMimeType(app, input.uri).substringBefore(';').lowercase()) {
                    "application/epub+zip" -> "epub"
                    "text/plain" -> "txt"
                    else -> error("请选择 TXT 或 EPUB 小说。")
                }
            }
        }
        val limit = if (extension == "txt") 16L * 1024 * 1024 else 80L * 1024 * 1024
        if (input is NovelOriginal.Drive && input.book.size !in 1L..limit)
            throw DriveBookFailure("${extension.uppercase()} 文件须有内容且不能超过 ${limit / 1024 / 1024} MB。")
        check(root.novelDirectoryExists() || root.mkdirs() && root.novelDirectoryExists()) { "无法建立本地小说目录。" }
        val staging = StorageFile(root, ".import-${randomUuid()}")
        check(!staging.exists() && staging.mkdir()) { "无法准备本地小说导入。" }
        try {
            check(staging.novelDirectoryExists()) { "无法准备本地小说导入。" }
            val original = StorageFile(staging, "original.$extension")
            when (input) {
                is NovelOriginal.Document -> copyDocument(input.uri, original, extension, limit)
                is NovelOriginal.Drive -> {
                    // The selected provider writes here directly. Its URL never becomes
                    // a platform document and there is no second full-size copy.
                    val space = staging.usableSpace
                    if (space in 1L until input.book.size)
                        throw DriveBookFailure("本机空间不足以保存原件，请清理后重新选择。")
                    val copied = try {
                        input.book.copyTo(original, limit)
                    } catch (cancelled: CancellationException) {
                        // A provider timeout need not mean the user cancelled this import.
                        currentCoroutineContext().ensureActive()
                        input.requireCurrent()
                        throw DriveBookFailure("网盘传输中断，请检查连接后重新选择。")
                    }
                    currentCoroutineContext().ensureActive()
                    input.requireCurrent()
                    if (copied != input.book.size || original.localFileSize() != copied)
                        throw DriveBookFailure("网盘原件未完整传入，请重新选择。")
                    onDriveCopied()
                }
            }
            currentCoroutineContext().ensureActive()
            val bookId = sha256File(original.path)
            currentCoroutineContext().ensureActive()
            if (expectedId != null && expectedId != bookId) {
                val message = "文件内容与原书不一致。请重新选择导入这本书时的原件。"
                if (input is NovelOriginal.Drive) throw DriveBookFailure(message)
                error(message)
            }
            if (bookId in imported) return@withContext onPublished(null)
            val destination = directory(bookId)
            val fallbackTitle = name.substringBeforeLast('.', name).trim().ifBlank { "本地小说" }
            val result = localPublication.withLock {
                currentCoroutineContext().ensureActive()
                publish(bookId, destination, staging, original, extension, fallbackTitle, expectedId != null, snapshot)
            }
            // Record the local commit on this dispatcher. A cancellation on the
            // return trip to the window must not lose an already published file.
            onPublished(result)
        } finally {
            if (!staging.retireNovelGeneration()) withContext(NonCancellable) {
                // A cancelled transport may still be releasing its Windows file handle.
                delay(200L)
                staging.retireNovelGeneration()
            }
        }
    }

    private suspend fun copyDocument(uri: String, original: StorageFile, extension: String, limit: Long) {
        val buffer = ByteArray(64 * 1024)
        var copied = 0L
        openDocument(app, uri).use { input ->
            original.outputStream().use { output ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    copied += count
                    require(copied <= limit) { "${extension.uppercase()} 文件超过 ${limit / 1024 / 1024} MB。" }
                    output.write(buffer, length = count)
                }
            }
        }
        require(copied > 0) { "所选小说没有内容。" }
    }

    private suspend fun publish(
        bookId: String, destination: StorageFile, staging: StorageFile, original: StorageFile,
        extension: String, fallbackTitle: String, repair: Boolean, snapshot: () -> NovelLibraryState,
    ): LocalNovelImport {
        val key = NovelBookKey(id, bookId)
        val exists = destination.novelDirectoryExists()
        val oldIndex = if (exists) recoverableIndex(destination) else null
        val oldStamp = if (exists) StorageFile(destination, CONTENT_STAMP)
            .takeIf { it.localFileSize() == 64L }?.readText()?.takeIf(localBookId::matches) else null
        val saved = snapshot()
        check(!saved.readUnavailable) { "请先恢复小说阅读记录。" }
        if (!repair && oldIndex != null && oldStamp != null && oldIndex.layout() == 2 && oldIndex.has("blocks") &&
            intact(destination, bookId, extension, oldStamp)) {
            val titles = oldIndex.getJSONArray("chapters")
            val counts = oldIndex.getJSONArray("blocks")
            snapshot().requireLocalPositions(key) { ordinal, chapter, block ->
                ordinal < titles.length() && chapter.locator == chapterLocator(chapter.id, 2) &&
                    chapter.title == titles.getString(ordinal) && block < counts.getString(ordinal).toInt()
            }
            currentCoroutineContext().ensureActive()
            return LocalNovelImport(readBook(bookId, destination, oldIndex), reused = true, repaired = false)
        }
        val previousBook = saved.saved.firstOrNull { it.key == key }
            ?: saved.progress.firstOrNull { it.book.key == key }?.book
            ?: saved.chapterProgress.firstOrNull { it.book.key == key }?.book
            ?: saved.bookmarks.firstOrNull { it.book.key == key }?.book
        val cursor = saved.chapterProgress.firstOrNull { it.book.key == key }?.chapter
            ?: saved.progress.firstOrNull { it.book.key == key }?.chapter
            ?: saved.bookmarks.firstOrNull { it.book.key == key }?.chapter
        val layout = oldIndex?.layout() ?: when {
            oldStamp != null -> 2
            cursor != null -> if (cursor.locator == cursor.id) 1 else 2
            exists -> 1
            else -> 2
        }
        val title = oldIndex?.optString("title")?.takeIf(String::isNotBlank)
            ?: previousBook?.title?.takeIf(String::isNotBlank) ?: fallbackTitle
        val writer = LocalNovelWriter(staging, legacy = layout == 1)
        val metadata = parseLocalNovel(original, extension, title, writer)
        writer.finish(metadata, layout, extension, bookId)
        // Read back before exposing a directory. An oversized or unreadable
        // index must not block every future import of the same original.
        val index = readIndex(staging)
        readBook(bookId, staging, index)
        val priorTitles = oldIndex?.getJSONArray("chapters")
        if (priorTitles != null) {
            require(priorTitles.length() == writer.titles.size &&
                writer.titles.indices.all { priorTitles.getString(it) == writer.titles[it] }) { INCOMPATIBLE }
        }
        val exact = oldStamp != null && oldStamp == writer.stamp
        // A known prior receipt that disagrees with this extraction cannot
        // safely be replaced, even if some chapter labels still happen to match.
        require(oldStamp == null || exact) { INCOMPATIBLE }
        val patches = if (exists) planRepair(destination, staging, extension, oldIndex != null, exact) else emptyList()
        val latest = snapshot()
        check(!latest.readUnavailable) { "请先恢复小说阅读记录。" }
        latest.requireLocalPositions(key) { ordinal, chapter, block ->
            chapter.locator == chapterLocator(chapter.id, layout) && writer.titles.getOrNull(ordinal) == chapter.title &&
                block < writer.blockCounts[ordinal]
        }
        currentCoroutineContext().ensureActive()
        check(root.novelDirectoryExists() && destination.novelDirectoryExists() == exists) { "本地副本已变化，请重新选择。" }
        if (!exists) {
            check(staging.renameTo(destination)) { "无法保存本地小说，请检查可用空间。" }
        } else {
            // No directory replacement or deletion. Each repaired file is
            // independently usable, with a missing/broken index published last.
            for (patch in patches) {
                val target = StorageFile(destination, patch.name)
                check(target.localFileSize() == patch.length && target.lastModified() == patch.modified &&
                    StorageFile(staging, patch.name).renameTo(target)) { "本地副本已变化或写入失败，请重新选择。" }
            }
        }
        lastIndex.value = null
        val book = readBook(bookId, destination, readIndex(destination))
        return LocalNovelImport(book, reused = exists && patches.isEmpty(), repaired = patches.isNotEmpty())
    }

    private suspend fun intact(folder: StorageFile, bookId: String, extension: String, expected: String): Boolean {
        val original = StorageFile(folder, "original.$extension")
        if ((original.localFileSize() ?: 0L) !in 1L..(80L * 1024 * 1024) || sha256File(original.path) != bookId) return false
        val files = mutableMapOf<String, String>()
        var size = 0L
        for (path in folder.novelChildren()) {
            currentCoroutineContext().ensureActive()
            val name = path.name
            if (name != "book.json" && !name.localChapterFile() && !localImageName.matches(name)) continue
            val file = StorageFile(path)
            size += file.localFileSize() ?: return false
            if (files.size > 14_000 || size > 164L * 1024 * 1024) return false
            files[name] = sha256File(file.path)
        }
        return contentStamp(bookId, files) == expected
    }

    private fun recoverableIndex(folder: StorageFile): JSONObject? {
        val file = StorageFile(folder, "book.json")
        val length = file.localFileSize() ?: return null
        if (length == 0L) return null
        check(length <= INDEX_LIMIT) { "本地小说目录过大，已保留原有副本。" }
        val text = file.readText()
        val data = try { JSONObject(text) } catch (_: Exception) { return null }
        // Do not interpret a newer or unknown format as a broken legacy index.
        data.layout()
        val chapters = data.getJSONArray("chapters")
        require(chapters.length() in 1..10_000 && data.getString("title").isNotBlank()) { INCOMPATIBLE }
        return data
    }

    private data class Repair(val name: String, val length: Long?, val modified: Long)

    private suspend fun planRepair(
        folder: StorageFile, staging: StorageFile, extension: String, validIndex: Boolean, exact: Boolean,
    ): List<Repair> {
        val candidates = staging.novelChildren().mapTo(mutableSetOf()) { it.name }
        val changes = mutableListOf<Repair>()
        for (path in folder.novelChildren()) {
            currentCoroutineContext().ensureActive()
            val name = path.name
            val isChapter = name.localChapterFile()
            if (name == "original.txt" || name == "original.epub") require(name == "original.$extension") { INCOMPATIBLE }
            if (isChapter || localImageName.matches(name)) require(name in candidates) { INCOMPATIBLE }
            if (!candidates.remove(name)) continue
            val current = StorageFile(path)
            val length = checkNotNull(current.localFileSize())
            val modified = current.lastModified()
            if (name == "book.json") {
                if (!validIndex) changes += Repair(name, length, modified)
                continue
            }
            val fresh = StorageFile(staging, name)
            if (length == fresh.length() && sha256File(current.path) == sha256File(fresh.path)) continue
            // Existing, readable chapter content is stronger evidence than
            // matching titles. Do not remap it on a changed parser or edition.
            if (isChapter && !exact && length > 0) {
                require(length <= CHAPTER_LIMIT) { INCOMPATIBLE }
                val content = current.readText()
                val rows = try { JSONArray(content) } catch (_: Exception) { null }
                require(rows == null || rows.length() == 0) { INCOMPATIBLE }
            }
            if (length > 0 && (name.startsWith("original.") || localImageName.matches(name) && !exact)) error(INCOMPATIBLE)
            changes += Repair(name, length, modified)
        }
        for (missing in candidates) changes += Repair(missing, null, 0L)
        return changes.sortedBy { it.name == "book.json" }
    }

    override suspend fun detail(bookId: String): NovelDetail = withContext(Dispatchers.IO) {
        check(root.novelDirectoryExists() && directory(bookId).novelDirectoryExists()) { "此设备缺少本地副本，请选择同一原件恢复。" }
        readDetail(bookId, directory(bookId))
    }

    override suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument = withContext(Dispatchers.IO) {
        val folder = directory(bookId)
        check(root.novelDirectoryExists() && folder.novelDirectoryExists()) { "此设备缺少本地副本，请选择同一原件恢复。" }
        val index = chapterIndex(bookId, folder)
        require(localChapterId.matches(chapter.id) && chapter.id.drop(1).toInt() in 1..index.count &&
            chapter.locator == chapterLocator(chapter.id, index.layout)) { "本地章节与当前目录不匹配。" }
        val file = StorageFile(folder, "${chapter.id}.json")
        require((file.localFileSize() ?: 0L) in 1L..CHAPTER_LIMIT.toLong()) { "本地章节已损坏或缺失。" }
        val content = JSONArray(file.readText())
        val blocks = (0 until content.length()).map { index ->
            if (index % 512 == 0) currentCoroutineContext().ensureActive()
            val row = content.getJSONObject(index)
            if (row.has("text")) NovelBlock.Text(row.getString("text"))
            else {
                val name = row.getString("image")
                require(localImageName.matches(name)) { "本地插图记录无效。" }
                val image = StorageFile(folder, name)
                require((image.localFileSize() ?: 0L) > 0) { "本地插图缺失。" }
                NovelBlock.Image(image.toURI())
            }
        }
        require(blocks.isNotEmpty()) { "本地章节没有可阅读内容。" }
        NovelDocument(blocks)
    }

    // A large local catalogue can be several megabytes. Keep only the last
    // validated header while turning pages, never the documents themselves.
    private fun chapterIndex(id: String, folder: StorageFile): LocalChapterIndex {
        val file = StorageFile(folder, "book.json")
        val length = file.localFileSize() ?: error("本地小说目录缺失。")
        val modified = file.lastModified()
        lastIndex.value?.takeIf {
            modified > 0 && it.id == id && it.modified == modified && it.length == length
        }?.let { return it }
        val data = readIndex(folder)
        return LocalChapterIndex(id, length, modified, data.getJSONArray("chapters").length(), data.layout())
            .also { lastIndex.value = it }
    }

    private fun directory(bookId: String): StorageFile {
        require(localBookId.matches(bookId)) { "本地作品标识无效。" }
        return StorageFile(root, bookId)
    }

    // Restoring a portable shelf does not copy the local files. Check just
    // the directory and index on the shelf, never walk all chapter assets.
    suspend fun missingCopies(keys: Set<NovelBookKey>): Set<NovelBookKey> = withContext(Dispatchers.IO) {
        if (keys.isEmpty()) return@withContext emptySet()
        if (!root.novelDirectoryExists()) return@withContext keys
        keys.filterTo(mutableSetOf()) { key ->
            currentCoroutineContext().ensureActive()
            novelResult {
                val dir = directory(key.id)
                !dir.novelDirectoryExists() ||
                    (StorageFile(dir, "book.json").localFileSize() ?: 0L) !in 1L..INDEX_LIMIT.toLong()
            }.getOrDefault(true)
        }
    }

    // Only published, content-addressed copies belong to this inventory.
    // A book can survive removal from the shelf, or a failed shelf write.
    internal suspend fun copies(includeBooks: Boolean = true): List<LocalNovelCopy> = withContext(Dispatchers.IO) {
        root.novelChildren().filter { localBookId.matches(it.name) }.map { path ->
            currentCoroutineContext().ensureActive()
            val folder = StorageFile(path)
            val bytes = folder.novelDirectoryBytes()
            if (!includeBooks) return@map LocalNovelCopy(folder.name, bytes, null, null, null)
            novelResult {
                val data = readIndex(folder)
                val format = when {
                    StorageFile(folder, "original.epub").isFile -> "EPUB"
                    StorageFile(folder, "original.txt").isFile -> "TXT"
                    else -> null
                }
                LocalNovelCopy(folder.name, bytes, readBook(folder.name, folder, data), format,
                    data.getJSONArray("chapters").length())
            }.getOrElse { LocalNovelCopy(folder.name, bytes, null, null, null) }
        }.sortedByDescending { it.bytes }
    }

    private fun readIndex(folder: StorageFile): JSONObject {
        val index = StorageFile(folder, "book.json")
        require((index.localFileSize() ?: 0L) in 1L..INDEX_LIMIT.toLong()) { "本地小说导入记录不可用。" }
        val data = JSONObject(index.readText())
        data.layout()
        val titles = data.getJSONArray("chapters")
        require(titles.length() in 1..10_000) { "本地小说目录无效。" }
        return data
    }

    private fun readBook(bookId: String, folder: StorageFile, data: JSONObject): NovelBook {
        val titles = data.getJSONArray("chapters")
        val coverName = data.optString("cover")
        val cover = coverName.takeIf(localImageName::matches)?.let { StorageFile(folder, it) }
            ?.takeIf { (it.localFileSize() ?: 0L) > 0L }?.toURI().orEmpty()
        return NovelBook(id, bookId, data.getString("title"), data.optString("author"), cover,
            data.optString("summary"), latest = titles.getString(titles.length() - 1))
    }

    private fun readDetail(bookId: String, folder: StorageFile): NovelDetail {
        val data = readIndex(folder)
        val titles = data.getJSONArray("chapters")
        val layout = data.layout()
        val chapters = List(titles.length()) { i ->
            val id = "c${i + 1}"
            NovelChapter(id, titles.getString(i), chapterLocator(id, layout))
        }
        return NovelDetail(readBook(bookId, folder, data), listOf(NovelVolume("local", "目录", chapters)))
    }
}

internal data class LocalNovelMetadata(
    val title: String,
    val author: String = "",
    val summary: String = "",
    val cover: String = "",
)

internal class LocalNovelWriter(private val directory: StorageFile, val legacy: Boolean) {
    val titles = mutableListOf<String>()
    val blockCounts = mutableListOf<Int>()
    private var savedImages = 0
    private var savedBytes = 0L
    private val files = mutableMapOf<String, String>()
    var stamp: String? = null
        private set

    private fun save(name: String, bytes: ByteArray) {
        StorageFile(directory, name).writeBytes(bytes)
        if (!legacy) files[name] = bytes.contentDigest()
    }

    fun image(bytes: ByteArray, extension: String): String {
        require(bytes.isNotEmpty() && savedImages < 4_000) { "EPUB 插图数量或大小超出限制。" }
        val name = "i${++savedImages}.$extension"
        require(localImageName.matches(name)) { "EPUB 插图格式不受支持。" }
        reserve(bytes.size)
        save(name, bytes)
        return name
    }

    fun chapter(title: String, blocks: List<NovelBlock>) {
        if (blocks.isEmpty()) return
        require(titles.size < 10_000) { "目录章节超过导入限制。" }
        val content = JSONArray(blocks.map {
            when (it) {
                is NovelBlock.Text -> JSONObject().put("text", it.text)
                is NovelBlock.Image -> JSONObject().put("image", it.url)
            }
        }).toString().encodeToByteArray()
        require(content.size <= CHAPTER_LIMIT) { "章节正文超过导入大小限制。" }
        val number = titles.size + 1
        reserve(content.size)
        save("c$number.json", content)
        blockCounts += blocks.size
        titles += title.trim().take(300).ifBlank { "第 $number 节" }
    }

    fun finish(metadata: LocalNovelMetadata, layout: Int, extension: String, bookId: String) {
        require(titles.isNotEmpty()) { "文件里没有可阅读的章节。" }
        val index = JSONObject().put("version", 1).put("title", metadata.title.take(300))
            .put("author", metadata.author.take(300)).put("summary", metadata.summary.take(4_000))
            .put("cover", metadata.cover).put("chapters", JSONArray(titles))
            .put("layout", layout).put("format", extension).put("blocks", JSONArray(blockCounts.map { it.toString() }))
        val bytes = index.toString().encodeToByteArray()
        require(bytes.size <= INDEX_LIMIT) { "章节目录超过 4 MB，请拆分后导入。" }
        save("book.json", bytes)
        if (!legacy) {
            val digest = contentStamp(bookId, files)
            StorageFile(directory, CONTENT_STAMP).writeText(digest)
            stamp = digest
        }
    }

    private fun reserve(size: Int) {
        savedBytes += size
        require(savedBytes <= 160L * 1024 * 1024) { "解包后的小说超过导入大小限制。" }
    }
}

internal expect suspend fun parseLocalNovel(
    original: StorageFile,
    extension: String,
    fallbackTitle: String,
    output: LocalNovelWriter,
): LocalNovelMetadata
