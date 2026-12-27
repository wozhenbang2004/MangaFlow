package dev.mangaflow.novel

import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.nodes.TextNode
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.plugins.publicPluginUrl
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.Request
import dev.mangaflow.net.retryAfterMillis

internal expect fun decodeNovelText(bytes: ByteArray, encoding: String): String
internal expect fun encodeNovelQuery(query: String, encoding: String): String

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
                retryAfterMillis(response.header("Retry-After"))?.let { (it + 999L) / 1_000L }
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
