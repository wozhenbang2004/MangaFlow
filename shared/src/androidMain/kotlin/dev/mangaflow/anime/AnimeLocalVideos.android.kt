package dev.mangaflow.anime

import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import dev.mangaflow.anime.player.AnimeDocumentVideo
import dev.mangaflow.anime.player.AnimeLocalMediaLease
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.storage.LocalDocument
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer

internal actual suspend fun localAnimeFolder(context: PlatformContext, uri: String): List<LocalDocument> {
    val tree = Uri.parse(uri)
    require(tree.scheme == "content" && DocumentsContract.isTreeUri(tree))
    val resolver = context.contentResolver
    val documents = mutableListOf<LocalDocument>()
    val visited = mutableSetOf<String>()
    var count = 0
    suspend fun visit(parent: String, prefix: String, depth: Int) {
        currentCoroutineContext().ensureActive()
        require(depth <= 12)
        if (!visited.add(parent)) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val directories = mutableListOf<Pair<String, String>>()
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        checkNotNull(resolver.query(children, columns, null, null, null)).use { cursor ->
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                require(++count <= 20_000)
                val id = cursor.getString(0) ?: continue
                val name = cursor.getString(1)?.replace('/', '_')?.replace('\\', '_') ?: continue
                val mime = cursor.getString(2)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) directories += id to name
                else if (isLocalVideoName(name)) {
                    val child = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    documents += LocalDocument(child.toString(), prefix + name)
                    require(documents.size <= LOCAL_VIDEO_LIMIT)
                }
            }
        }
        for ((id, name) in directories) visit(id, "$prefix$name/", depth + 1)
    }
    visit(DocumentsContract.getTreeDocumentId(tree), "", 0)
    return documents
}

/** Only seekable read-only documents can back a native player lease. No URI is handed to the network stack. */
internal actual fun localAnimeFile(context: PlatformContext, document: LocalDocument): LocalAnimeFile {
    val uri = Uri.parse(document.uri)
    require(uri.scheme == "content" && !uri.authority.isNullOrEmpty() && DocumentsContract.isDocumentUri(context, uri))
    val resolver = context.contentResolver
    val identity = "${uri.authority}:${DocumentsContract.getDocumentId(uri)}"
    fun open(): AndroidDocumentVideo {
        val modified = resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L } ?: 0L
        val descriptor = checkNotNull(resolver.openFileDescriptor(uri, "r"))
        try {
            return AndroidDocumentVideo(descriptor, identity, modified)
        } catch (failure: Throwable) {
            runCatching { descriptor.close() }
            throw failure
        }
    }
    val selected = open()
    selected.close()
    val key = selected.key
    val mime = selected.mime
    return LocalAnimeFile(key, document.name, selected.size, mime) {
        val reader = open()
        if (reader.key != key || reader.mime != mime) {
            reader.close()
            error("视频或读取授权已变化，请重新选择。")
        }
        AnimeLocalMediaLease("document", emptyMap(), document = reader) { runCatching { reader.close() } }
    }
}

private class AndroidDocumentVideo(
    descriptor: ParcelFileDescriptor, identity: String, modified: Long,
) : AnimeDocumentVideo {
    private val input = ParcelFileDescriptor.AutoCloseInputStream(descriptor)
    override val size = descriptor.statSize.also { require(it > 0L) }
    private val stamp = localVideoStamp(identity, size, modified) { position, length ->
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val count = read(position + offset, buffer, offset, length - offset)
            check(count > 0)
            offset += count
        }
        buffer
    }
    val key = stamp.first
    override val mime = stamp.second
    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int =
        input.channel.read(ByteBuffer.wrap(buffer, offset, length), position)
    override fun close() = input.close()
}
