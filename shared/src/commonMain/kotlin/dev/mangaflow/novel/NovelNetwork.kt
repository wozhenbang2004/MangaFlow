package dev.mangaflow.novel

import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.nodes.TextNode
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.SourceHttp
import dev.mangaflow.data.SourceResponse
import dev.mangaflow.data.plugins.publicPluginUrl
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.NetworkFailureKind
import dev.mangaflow.net.NetworkTransferException
import dev.mangaflow.net.Request
import dev.mangaflow.net.retryAfterMillis
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal expect fun decodeNovelText(bytes: ByteArray, encoding: String): String
internal expect fun encodeNovelQuery(query: String, encoding: String): String

/** Check connectivity at the actual request boundary. Offline archives, embedded directories
 * and an already loaded Copy volume can still be read without contacting the provider. */
internal class NovelHttp(private val route: String, private val policy: ExperiencePolicyStore?) {
    private val http = SourceHttp(sourceId = route)

    suspend fun request(
        request: Request, operation: String, publicUrl: String,
        pinnedRoute: DownloadRouteSnapshot? = null, maximumBytes: Long = SourceHttp.MAX_TEXT_BYTES,
        decodeText: ((ByteArray) -> String)? = null,
    ): SourceResponse {
        currentCoroutineContext().ensureActive()
        if (policy?.usage?.value?.resources?.networkAvailable == false)
            throw NetworkTransferException(NetworkFailureKind.NO_NETWORK, "设备当前离线，联网后可重试。")
        return try {
            http.request(request, operation, publicUrl, pinnedRoute = pinnedRoute, maximumBytes = maximumBytes,
                decodeText = decodeText)
        } catch (failure: SourceException) {
            // SourceHttp owns origin-wide cooldowns. Let background work on this same route
            // yield to other providers too, including a pause learned outside this screen.
            observe(failure)
            throw failure
        }
    }

    private fun observe(failure: SourceException) {
        val store = policy ?: return
        if (failure.httpStatus != 429 && failure.httpStatus != 503) return
        val seconds = failure.retryAfterSeconds.coerceIn(0L, 86_400L)
        val remaining = store.sourceCooldownRemainingMillis(route)
        // A rejection from the local origin gate reports whole seconds rounded upwards.
        // Repeated taps must not keep extending that deadline.
        if (remaining > 0L && (remaining + 999L) / 1_000L >= seconds) return
        store.recordTransfer(route, failure.httpStatus, bytes = 0L, elapsed = 0L,
            retryAfter = seconds.takeIf { it > 0L }?.toString(), failed = true)
    }

    // Copy also delivers refusals in a JSON envelope on HTTP 200. Never render the
    // server's raw message, or assume this public request invalidated a saved login.
    fun rejectCopy(url: HttpUrl, code: Int, response: SourceResponse): Nothing {
        val seconds = response.retryAfterSeconds.takeIf { it > 0L }
            ?: when (code) { 209, 429 -> 60L; 503 -> 30L; else -> 0L }
        val message = when (code) {
            401 -> "拷贝要求在原站登录，请核对访问权限。"
            403 -> "拷贝拒绝访问，请在原站核对权限。"
            209, 210 -> "拷贝要求额外验证，请查看原站提示。"
            429 -> "拷贝限制了请求频率。"
            503 -> "拷贝暂时繁忙。"
            else -> "拷贝暂未返回有效数据，请稍后重试。"
        }
        if (code == 209 || code == 210 || code == 429 || code == 503 ||
            seconds > 0L && (code == 403 || code == 408 || code in 500..599))
            SourceHttp.deferRequests(url.toString(), code, seconds)
        val failure = SourceException(message, retryAfterSeconds = seconds,
            httpStatus = code.takeIf { it == 209 || it == 210 || it in 400..599 })
        observe(failure)
        throw failure
    }
}

internal fun novelMediaUrl(raw: String, base: String): String? {
    val value = raw.trim().takeIf { it.isNotEmpty() } ?: return null
    val absolute = value.toHttpUrlOrNull()
        ?: base.toHttpUrlOrNull()?.resolve(value)
        ?: return null
    return runCatching { publicPluginUrl(absolute.toString()).newBuilder().fragment(null).build().toString() }.getOrNull()
}

private val paragraphTags = setOf("p", "div", "section", "article", "li", "blockquote", "pre", "h1", "h2", "h3", "h4", "figure", "figcaption")
private val ignoredTags = setOf("script", "style", "noscript", "iframe", "object", "button", "input", "svg", "rt", "rp")
private val htmlSpaces = Regex("[\\t\\r\\n ]+")

internal fun novelHtmlBlocks(root: Element, referer: String = ""): List<NovelBlock> {
    val blocks = mutableListOf<NovelBlock>()
    val text = StringBuilder()
    fun flush() {
        val paragraph = text.toString().trim()
        if (paragraph.isNotEmpty()) blocks += NovelBlock.Text(paragraph)
        text.clear()
    }
    fun visit(node: Node, depth: Int) {
        if (depth > 96) return
        when (node) {
            is TextNode -> text.append(node.getWholeText().replace(htmlSpaces, " "))
            is Element -> {
                val tag = node.tagName()
                if (tag in ignoredTags || node.hasAttr("hidden")) return
                if (tag == "br" || tag == "hr") {
                    flush()
                    return
                }
                if (tag == "img") {
                    flush()
                    val url = listOf("data-src", "data-original", "data-lazy-src", "src")
                        .firstNotNullOfOrNull { attribute -> novelMediaUrl(node.attr(attribute), node.baseUri().ifBlank { referer }) }
                    if (url != null) blocks += NovelBlock.Image(url, referer)
                    return
                }
                val paragraph = tag in paragraphTags
                if (paragraph) flush()
                node.childNodes().forEach { visit(it, depth + 1) }
                if (paragraph) flush()
            }
        }
    }
    visit(root, 0)
    flush()
    return blocks
}

internal fun novelRouteId(sourceId: String): String = if (sourceId == "copy") sourceId else "novel-" + sourceId

internal fun novelCoverUrl(book: NovelBook): String? =
    book.cover.takeIf { book.sourceId == "local_novel" && it.startsWith("file:///") }
        ?: novelMediaUrl(book.cover, "")

/** Only the public origin is needed for a cover. Never forward a search term or reader URL to a CDN. */
internal fun novelCoverOrigin(book: NovelBook): String? {
    if (book.url.isBlank() || book.sourceId == "local_novel") return null
    val origin = runCatching { publicPluginUrl(book.url) }.getOrNull() ?: return null
    return if (origin.port == 443) "https://${origin.host}/" else "https://${origin.host}:${origin.port}/"
}

internal suspend fun novelImageBytes(image: NovelBlock.Image, sourceId: String): ByteArray {
    val url = publicPluginUrl(image.url)
    val route = DownloadRoutingStore.activeSourceSnapshot(novelRouteId(sourceId))
    val client = NetworkClient(route = route, publicMediaOnly = true)
    try {
        val request = Request.Builder().url(url).header("Accept", "image/*")
        if (image.referer.isNotBlank()) {
            val reference = publicPluginUrl(image.referer)
            request.header("Referer", reference.toString())
        }
        val response = client.execute(request.build(), maximumBytes = 16L * 1024 * 1024)
        val type = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (!response.isSuccessful) {
            val retry = if (response.code == 429 || response.code == 503)
                retryAfterMillis(response.header("Retry-After"), serverDate = response.header("Date"))?.let { (it + 999L) / 1_000L }
                    ?: if (response.code == 429) 60L else 30L
            else 0L
            throw SourceException("来源未返回插图。", retryAfterSeconds = retry, httpStatus = response.code)
        }
        require(response.bytes.isNotEmpty() &&
            (type.startsWith("image/") && type != "image/svg+xml" || type == "application/octet-stream" && hasNovelImageHeader(response.bytes))) {
            "插图下载失败或格式不受支持（HTTP ${response.code}）"
        }
        return response.bytes
    } finally {
        client.close()
    }
}

private fun hasNovelImageHeader(bytes: ByteArray): Boolean {
    if (bytes.size < 12) return false
    val header = bytes.copyOfRange(0, 12).decodeToString()
    return (bytes[0].toInt() and 0xff) == 0xff && (bytes[1].toInt() and 0xff) == 0xd8 ||
        header.startsWith("\uFFFDPNG\r\n") || header.startsWith("GIF8") ||
        header.startsWith("RIFF") && header.endsWith("WEBP") ||
        header.substring(4, 8) == "ftyp"
}
