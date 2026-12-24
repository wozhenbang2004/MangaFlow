package dev.mangaflow.anime.downloads

import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.storage.StorageFile

/** Preserve the original manifest cap; only a bounded additive member may sit outside it. */
internal fun readAnimeManifest(file: StorageFile, originalLimit: Long, additiveMember: String,
    allowance: Long, alternativeMember: String? = null, read: () -> String): JSONObject {
    val size = file.length()
    require(size in 1L..(originalLimit + allowance))
    val text = read()
    val document = JSONObject(text)
    if (size > originalLimit) {
        // Our writer uses compact JSON. Do not allow arbitrary padding or a larger base document.
        val key = if (!document.isNull(additiveMember)) additiveMember
            else alternativeMember?.takeUnless(document::isNull)
        require(key != null && document.toString() == text &&
            text.encodeToByteArray().size.toLong() == size)
        val member = document.remove(key)
        val originalSize = document.toString().encodeToByteArray().size.toLong()
        require(originalSize in 1L..originalLimit && size - originalSize in 1L..allowance)
        document.put(key, member)
    }
    return document
}
