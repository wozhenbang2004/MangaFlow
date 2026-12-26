package dev.mangaflow.novel

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.sha256File
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.filesDir
import dev.mangaflow.storage.documentDisplayName
import dev.mangaflow.storage.documentMimeType
import dev.mangaflow.storage.openDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val localBookId = Regex("[a-f0-9]{64}")
private val localChapterId = Regex("c[1-9][0-9]{0,4}")
private val localImageName = Regex("i[1-9][0-9]{0,4}\\.(?:png|jpg|gif|webp|avif|bmp)")

internal data class LocalNovelCopy(val id: String, val bytes: Long, val book: NovelBook?)

internal class LocalNovelSource(context: PlatformContext) : NovelSource {
    override val id = "local_novel"
    override val label = "本地小说"
    override val canSearch = false
    private val app = applicationContext(context)
    private val root = StorageFile(app.filesDir, "local-novels")
    private val publication = Mutex()

    override suspend fun search(query: String, page: Int): NovelPage = NovelPage()

    suspend fun importDocument(uri: String, name: String): NovelBook = withContext(Dispatchers.IO) {
        val displayName = name.ifBlank { documentDisplayName(app, uri) }
        val extension = when (displayName.substringAfterLast('.', "").lowercase()) {
            "epub" -> "epub"
            "txt" -> "txt"
            else -> when (documentMimeType(app, uri).substringBefore(';').lowercase()) {
                "application/epub+zip" -> "epub"
                "text/plain" -> "txt"
                else -> error("请选择 TXT 或 EPUB 小说。")
            }
        }
        check(root.isDirectory || root.mkdirs()) { "无法建立本地小说目录。" }
        val staging = StorageFile(root, ".import-${randomUuid()}")
        check(staging.mkdir()) { "无法准备本地小说导入。" }
        try {
            val original = StorageFile(staging, "original.$extension")
            val limit = if (extension == "txt") 16L * 1024 * 1024 else 80L * 1024 * 1024
            val buffer = ByteArray(64 * 1024)
            var copied = 0L
            openDocument(app, uri).use { input ->
                original.outputStream().use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= limit) { "所选小说超过导入大小限制。" }
                        output.write(buffer, length = count)
                    }
                }
            }
            require(copied > 0) { "所选小说没有内容。" }
            val bookId = sha256File(original.path)
            val destination = directory(bookId)
            publication.withLock {
                if (destination.isDirectory) return@withContext readDetail(bookId, destination).book
            }
            val fallbackTitle = displayName.substringBeforeLast('.', displayName).trim().ifBlank { "本地小说" }
            val writer = LocalNovelWriter(staging)
            val metadata = parseLocalNovel(original, extension, fallbackTitle, writer)
            writer.finish(metadata)
            currentCoroutineContext().ensureActive()
            publication.withLock {
                if (!destination.isDirectory && !staging.renameTo(destination)) {
                    check(destination.isDirectory) { "无法保存本地小说，请检查可用空间。" }
                }
                readDetail(bookId, destination).book
            }
        } finally {
            if (staging.isDirectory) staging.deleteRecursively()
        }
    }

    override suspend fun detail(bookId: String): NovelDetail = withContext(Dispatchers.IO) {
        readDetail(bookId, directory(bookId))
    }

    override suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument = withContext(Dispatchers.IO) {
        val folder = directory(bookId)
        // Local IDs are a contiguous 1-based sequence. Turning one page does
        // not need to allocate the whole chapter list again.
        val count = readIndex(folder).getJSONArray("chapters").length()
        require(localChapterId.matches(chapter.id) && chapter.id.drop(1).toInt() in 1..count) { "本地章节已不可用。" }
        val file = StorageFile(folder, "${chapter.id}.json")
        require(file.isFile && file.length() in 1L..(25L * 1024 * 1024)) { "本地章节已损坏或缺失。" }
        val content = JSONArray(file.readText())
        val blocks = (0 until content.length()).map { index ->
            val row = content.getJSONObject(index)
            if (row.has("text")) NovelBlock.Text(row.getString("text"))
            else {
                val name = row.getString("image")
                require(localImageName.matches(name)) { "本地插图记录无效。" }
                val image = StorageFile(folder, name)
                require(image.isFile && image.length() > 0) { "本地插图缺失。" }
                NovelBlock.Image(image.toURI())
            }
        }
        require(blocks.isNotEmpty()) { "本地章节没有可阅读内容。" }
        NovelDocument(blocks)
    }

    private fun directory(bookId: String): StorageFile {
        require(localBookId.matches(bookId)) { "本地作品标识无效。" }
        return StorageFile(root, bookId)
    }

    // Only published, content-addressed copies belong to this inventory.
    // A book can survive removal from the shelf, or a failed shelf write.
    internal suspend fun copies(includeBooks: Boolean = true): List<LocalNovelCopy> = withContext(Dispatchers.IO) {
        root.novelChildren().filter { localBookId.matches(it.name) }.map { path ->
            currentCoroutineContext().ensureActive()
            val folder = StorageFile(path)
            val bytes = folder.novelDirectoryBytes()
            val book = if (includeBooks) novelResult { readBook(folder.name, folder, readIndex(folder)) }.getOrNull() else null
            LocalNovelCopy(folder.name, bytes, book)
        }.sortedByDescending { it.bytes }
    }

    private fun readIndex(folder: StorageFile): JSONObject {
        val index = StorageFile(folder, "book.json")
        require(index.isFile && index.length() in 1L..(4L * 1024 * 1024)) { "本地小说导入记录不可用。" }
        val data = JSONObject(index.readText())
        require(data.getInt("version") == 1) { "本地小说记录版本不受支持。" }
        val titles = data.getJSONArray("chapters")
        require(titles.length() in 1..10_000) { "本地小说目录无效。" }
        return data
    }

    private fun readBook(bookId: String, folder: StorageFile, data: JSONObject): NovelBook {
        val titles = data.getJSONArray("chapters")
        val coverName = data.optString("cover")
        val cover = coverName.takeIf(localImageName::matches)?.let { StorageFile(folder, it) }
            ?.takeIf { it.isFile && it.length() > 0 }?.toURI().orEmpty()
        return NovelBook(id, bookId, data.getString("title"), data.optString("author"), cover,
            data.optString("summary"), latest = titles.getString(titles.length() - 1))
    }

    private fun readDetail(bookId: String, folder: StorageFile): NovelDetail {
        val data = readIndex(folder)
        val titles = data.getJSONArray("chapters")
        val chapters = List(titles.length()) { i -> NovelChapter("c${i + 1}", titles.getString(i)) }
        return NovelDetail(readBook(bookId, folder, data), listOf(NovelVolume("local", "目录", chapters)))
    }
}

internal data class LocalNovelMetadata(
    val title: String,
    val author: String = "",
    val summary: String = "",
    val cover: String = "",
)

internal class LocalNovelWriter(private val directory: StorageFile) {
    private val titles = mutableListOf<String>()
    private var savedImages = 0
    private var savedBytes = 0L

    fun image(bytes: ByteArray, extension: String): String {
        require(bytes.isNotEmpty() && savedImages < 4_000) { "EPUB 插图数量或大小超出限制。" }
        val name = "i${++savedImages}.$extension"
        require(localImageName.matches(name)) { "EPUB 插图格式不受支持。" }
        reserve(bytes.size)
        StorageFile(directory, name).writeBytes(bytes)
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
        require(content.size <= 25 * 1024 * 1024) { "章节正文超过导入大小限制。" }
        val number = titles.size + 1
        reserve(content.size)
        StorageFile(directory, "c$number.json").writeBytes(content)
        titles += title.trim().take(300).ifBlank { "第 $number 节" }
    }

    fun finish(metadata: LocalNovelMetadata) {
        require(titles.isNotEmpty()) { "文件里没有可阅读的章节。" }
        val index = JSONObject().put("version", 1).put("title", metadata.title.take(300))
            .put("author", metadata.author.take(300)).put("summary", metadata.summary.take(4_000))
            .put("cover", metadata.cover).put("chapters", JSONArray(titles))
        StorageFile(directory, "book.json").writeText(index.toString())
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
