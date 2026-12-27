package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.net.NetworkResponse
import dev.mangaflow.net.Request
import dev.mangaflow.platform.storage.StorageFile
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

private fun changedBook(): Nothing = throw DriveBookFailure("网盘文件已变化，请刷新目录后重新选择。")

private fun validBookResponse(response: NetworkResponse, size: Long): Boolean {
    val type = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    return response.code == 200 && response.header("Content-Range") == null &&
        response.header("Content-Encoding")?.equals("identity", true) != false &&
        response.header("Content-Length")?.let { it.toLongOrNull() == size } != false &&
        type !in setOf("text/html", "application/json", "text/xml", "application/xml", "application/xhtml+xml")
}

/** The selection's size and validator are checked on both sides of a single GET.
 * Never send credentials, DAV validators or cookies to a redirected storage URL.
 * Only the original server can attest to the DAV version, even after a CDN hop. */
internal suspend fun DavRequest.transferBook(
    origin: HttpUrl, file: CloudFile, target: StorageFile, checkActive: () -> Unit,
) {
    val size = requireNotNull(file.size)
    require(size in 1L..file.name.driveBookLimit() && file.version.isNotBlank() && origin.isHttps)
    suspend fun verify() {
        checkActive()
        val actual = inspect(origin, file.path).item
        if (actual.directory || actual.size != size || actual.version != file.version) changedBook()
        checkActive()
    }
    verify()
    val strong = file.version.takeIf {
        it.length in 2..1024 && it.first() == '"' && it.last() == '"' &&
            it.substring(1, it.lastIndex).all { c -> c.code in 0x21..0x7e && c != '"' }
    }
    var url = origin
    var received = 0L
    val prefix = ByteArray(minOf(size, 512L).toInt())
    target.outputStream().use { output ->
        for (hop in 0..5) {
            checkActive()
            val get = if (hop == 0) request(origin).apply {
                if (strong != null) header("If-Match", strong)
            } else Request.Builder().url(url.toString()).header("Accept-Encoding", "identity")
                .header("Cache-Control", "no-store").header("User-Agent", "MangaFlow-WebDAV")
            val reply = client.downloadWithHeaders(get.get().build(), size, onResponse = { info ->
                if (hop == 0 && strong != null && info.header("ETag")?.let { it != strong } == true) changedBook()
                validBookResponse(info, size)
            }) { bytes, count ->
                checkActive()
                if (received < prefix.size) {
                    val offset = received.toInt()
                    bytes.copyInto(prefix, offset, 0, minOf(count, prefix.size - offset))
                }
                output.write(bytes, length = count)
                received += count
            }
            when (reply.code) {
                200 -> {
                    if (!validBookResponse(reply, size)) throw DriveBookFailure("网盘未返回完整原件，请检查文件和授权。")
                    if (received != size) changedBook()
                    break
                }
                301, 302, 303, 307, 308 -> {
                    val next = reply.header("Location")?.let(url::resolve)
                    if (hop == 5 || next == null || !next.isHttps) throw DriveBookFailure("无法直读原件，请检查网盘的下载设置。")
                    url = animeMediaUrl(next.toString()).toString().toHttpUrl()
                }
                401 -> throw DriveAuthRequired()
                403 -> throw DriveBookFailure("网盘拒绝读取，请核对文件访问权限。")
                404, 410, 412 -> changedBook()
                429, 503 -> {
                    if (hop == 0) checkBackoff(reply)
                    throw DriveBookFailure("网盘暂时限制下载，请稍后再试。")
                }
                else -> throw DriveBookFailure("网盘未返回原件，请检查连接和文件。")
            }
        }
    }
    // A sign-in page served with 200 and an opaque MIME type must not become a TXT book.
    if (file.name.endsWith(".txt", ignoreCase = true)) {
        val start = prefix.decodeToString().removePrefix("\uFEFF").trimStart().lowercase()
        if (start.startsWith("<!doctype html") || start.startsWith("<html") || start.startsWith("<head>"))
            throw DriveBookFailure("网盘返回了网页，请重新授权后再试。")
    }
    verify()
}
