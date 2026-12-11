package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.NetworkResponse
import dev.mangaflow.net.Request
import dev.mangaflow.platform.sha256
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

internal const val PROBE_SIZE = 65536
private val partial = Regex("""bytes 0-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)

private fun ByteArray.isContainer(extension: String): Boolean {
    if (size < 1024) return false
    fun unsigned(offset: Int) = this[offset].toInt() and 255
    return when (extension) {
        "mp4", "m4v", "mov" -> decodeToString(4, 8) == "ftyp" &&
            decodeToString(8, 12).lowercase() !in setOf("heic", "mif1", "avif", "m4a ")
        "webm", "mkv" -> unsigned(0) == 0x1a && unsigned(1) == 0x45 && unsigned(2) == 0xdf && unsigned(3) == 0xa3
        "ts" -> (0..4).all { unsigned(it * 188) == 0x47 }
        else -> false
    }
}

/** A single unauthenticated read. Do not treat a share page, login page or playlist as a media file. */
internal suspend fun inspectVideoLink(client: NetworkClient, account: CloudAccount, input: String): RemoteMedia {
    val url = animeMediaUrl(input.trim()).toString().toHttpUrl()
    require(url.isHttps && url.port == 443 && url.queryParameterNames.none {
        it.lowercase() in setOf("access_token", "refresh_token", "authorization", "client_secret", "cookie",
            "password", "api_key", "apikey", "session", "sessionid", "token", "bearer")
    }) { "请选择不携带账号凭据的 HTTPS 视频直链" }
    val name = url.pathSegments.last()
    val extension = name.substringAfterLast('.', "").lowercase()
    require(CloudFile(account.id, "/$name").isVideo &&
        name.length in 5..175 && name.none { it in "/\\:*?\"<>|" || it.isISOControl() }) {
        "请使用包含视频文件名的下载直链，普通分享页无法提交云下载"
    }
    val (size, fingerprint) = client.videoSample(url, extension, followCdn = false)
    return RemoteMedia(account.id, url.toString(), url.host, name, size, account.importDir, fingerprint)
}

private suspend fun NetworkClient.mediaPrefix(url: HttpUrl, followCdn: Boolean): NetworkResponse {
    var address = url
    repeat(6) {
        val read = Request.Builder().url(address.toString()).header("User-Agent", OPEN_AGENT)
            .header("Range", "bytes=0-${PROBE_SIZE - 1}").header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-store").build()
        val reply = try {
            readPrefix(read, PROBE_SIZE, 15_000L) { it.code == 200 || it.code == 206 }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null } ?: error("无法检查视频直链，请确认地址有效")
        if (!followCdn || reply.code !in setOf(301, 302, 303, 307, 308)) return reply
        val next = reply.header("Location")?.let(address::resolve)
        require(next != null && next.isHttps) { "原文件地址无效，请重新检查任务" }
        address = animeMediaUrl(next.toString()).toString().toHttpUrl()
    }
    error("原文件地址重定向次数过多，请稍后再试")
}

internal suspend fun NetworkClient.videoSample(url: HttpUrl, extension: String, followCdn: Boolean): Pair<Long, String> {
    val sample = mediaPrefix(url, followCdn)
    return sample.videoSample(extension)
}

internal fun NetworkResponse.videoSample(extension: String): Pair<Long, String> {
    val sample = this
    val length = sample.header("Content-Length")?.toLongOrNull()
    val size = when (sample.code) {
        200 -> length
        206 -> partial.matchEntire(sample.header("Content-Range").orEmpty())?.groupValues
            ?.takeIf { it[1].toLongOrNull() == sample.bytes.size.toLong() - 1 &&
                (length == null || length == sample.bytes.size.toLong()) }?.get(2)?.toLongOrNull()
        else -> null
    }
    val type = sample.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
    check(size != null && size >= PROBE_SIZE && sample.bytes.size == PROBE_SIZE &&
        sample.header("Content-Encoding")?.equals("identity", true) != false &&
        (type == null || type.startsWith("video/") || type in setOf("application/octet-stream", "application/x-matroska")) &&
        sample.bytes.isContainer(extension)) {
        "未确认视频容器或长度，请选择可直接读取的原文件链接"
    }
    return size to videoFingerprint(sample.bytes)
}

internal fun videoFingerprint(bytes: ByteArray) =
    sha256(bytes).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
