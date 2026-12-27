package dev.mangaflow.storage

import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.storage.StorageFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okio.Buffer
import okio.FileSystem
import okio.HashingSource
import okio.SYSTEM
import okio.use as useOkio

/** Local integrity evidence for an actual completed transfer. A legacy page
 * cannot acquire a trusted original by hashing it for the first time on read. */
internal data class DownloadPageProof(
    val digest: String, val bytes: Long, val modified: Long, val suspect: Boolean = false,
) {
    fun matchesMetadata(size: Long, modifiedAt: Long?): Boolean =
        !suspect && modified > 0 && modifiedAt == modified && size == bytes
}

internal fun JSONObject.pageProofs(count: Int): Map<Int, DownloadPageProof> {
    val saved = optJSONObject("pageProofs") ?: return emptyMap()
    return buildMap {
        for (index in 0 until count) {
            val page = saved.optJSONObject(index.toString()) ?: continue
            val bytes = page.optLong("bytes")
            val digest = page.optString("sha256")
            if (bytes !in 1L..96L * 1024L * 1024L || digest.length != 64 ||
                !digest.all { it in '0'..'9' || it in 'a'..'f' }) continue
            put(index, DownloadPageProof(digest, bytes, page.optLong("modified"), page.optBoolean("suspect")))
        }
    }
}

internal fun JSONObject.writePageProofs(proofs: Map<Int, DownloadPageProof>) {
    if (proofs.isEmpty()) return
    val values = JSONObject()
    for ((index, proof) in proofs) values.put(index.toString(), JSONObject().apply {
        put("sha256", proof.digest)
        put("bytes", proof.bytes)
        put("modified", proof.modified)
        if (proof.suspect) put("suspect", true)
    })
    put("pageProofs", values)
}

/** Cancellable checks for explicit verification and for a resumed/decoded file.
 * A complete HTTP 200 is hashed in the output stream, without rereading the file. */
internal suspend fun pageContentDigest(file: StorageFile): String {
    val worker = currentCoroutineContext()
    val scratch = Buffer()
    return HashingSource.sha256(FileSystem.SYSTEM.source(file.nativePath)).useOkio { input ->
        while (true) {
            worker.ensureActive()
            if (input.read(scratch, 64L * 1024L) < 0L) break
            scratch.clear()
        }
        input.hash.hex()
    }
}
