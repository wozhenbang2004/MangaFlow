package dev.mangaflow.novel

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.nodes.TextNode
import dev.mangaflow.platform.storage.StorageFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringReader
import java.net.URI
import java.nio.charset.CharacterCodingException
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.w3c.dom.Element as XmlElement
import org.w3c.dom.NodeList
import org.xml.sax.InputSource

private val chapterHeading = Regex(
    """(?:第[0-9０-９零〇一二两三四五六七八九十百千]+[章节回话幕卷].{0,44}|(?:序章|序言|楔子|前言|尾声|后记|番外).{0,30}|chapter\s+[0-9]+.{0,55})""",
    RegexOption.IGNORE_CASE,
)

// Retain the old parser for repairs. Chapter numbers and block offsets in
// earlier backups refer to the exact segmentation produced at import time.
private val extendedHeading = Regex(
    """(?:第[ \t　]*[0-9０-９零〇一二两兩三四五六七八九十百千万萬]+[ \t　]*[章节節回话話幕卷].{0,44}|(?:序幕|序章|序言|楔子|前言|终章|終章|尾声|尾聲|后记|後記|番外).{0,30}|chapter[ \t　]+[0-9０-９]+.{0,55})""",
    RegexOption.IGNORE_CASE,
)

internal actual suspend fun parseLocalNovel(
    original: StorageFile,
    extension: String,
    fallbackTitle: String,
    output: LocalNovelWriter,
): LocalNovelMetadata = when (extension) {
    "epub" -> ZipFile(File(original.path)).use { parseEpub(it, fallbackTitle, output) }
    "txt" -> parseTxt(original.readBytes(), fallbackTitle, output)
    else -> error("此小说文件格式不受支持。")
}

private suspend fun parseTxt(bytes: ByteArray, title: String, output: LocalNovelWriter): LocalNovelMetadata {
    val text = when {
        bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte() ->
            decodeNovelText(bytes, "UTF-16LE")
        bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte() ->
            decodeNovelText(bytes, "UTF-16BE")
        else -> try {
            decodeNovelText(bytes, "UTF-8")
        } catch (_: CharacterCodingException) {
            try {
                decodeNovelText(bytes, "GB18030")
            } catch (_: CharacterCodingException) {
                error("文本编码无法识别，请另存为 UTF-8 TXT 后导入。")
            }
        }
    }
    require('\u0000' !in text) { "文本包含无法阅读的字节。" }
    val blocks = mutableListOf<NovelBlock>()
    var heading = title
    var part = 1
    var chars = 0
    val headings = if (output.legacy) chapterHeading else extendedHeading
    fun flush() {
        output.chapter(if (part == 1) heading else "${heading.take(272)} · 续 $part", blocks)
        blocks.clear()
        chars = 0
    }
    val context = currentCoroutineContext()
    for ((index, line) in text.lineSequence().withIndex()) {
        if (index % 512 == 0) context.ensureActive()
        val paragraph = line.trim()
        if (paragraph.isEmpty()) continue
        if (headings.matches(paragraph)) {
            flush()
            part = 1
            heading = paragraph
        }
        if (output.legacy) {
            blocks += NovelBlock.Text(paragraph)
            continue
        }
        // One unbroken line otherwise becomes one giant text layout and
        // one unusable bookmark. Prefer sentence ends and keep UTF-16 pairs.
        var start = 0
        while (start < paragraph.length) {
            context.ensureActive()
            if (chars >= 96_000 || blocks.size >= 2_400) {
                flush()
                part++
            }
            var end = minOf(start + 2_048, paragraph.length)
            if (end < paragraph.length) {
                for (i in end - 1 downTo start + 1_280) {
                    if (paragraph[i] in "。！？；…!?; ") {
                        end = i + 1
                        break
                    }
                }
                if (paragraph[end - 1].isHighSurrogate()) end--
            }
            blocks += NovelBlock.Text(paragraph.substring(start, end))
            chars += end - start
            start = end
        }
    }
    flush()
    return LocalNovelMetadata(title)
}

private data class EpubItem(val path: String, val type: String, val properties: List<String>)
private data class EpubLink(val path: String, val anchor: String)
private data class EpubHeading(val anchor: String, val title: String)
private val proseTags = setOf("p", "div", "article", "section", "li", "blockquote", "pre", "h1", "h2", "h3", "h4", "figure", "figcaption", "td", "dt", "dd")
private val skippedTags = setOf("script", "style", "noscript", "iframe", "object", "audio", "video", "rt", "rp")
private val htmlWhitespace = Regex("""[\t\r\n ]+""")

private suspend fun parseEpub(zip: ZipFile, fallbackTitle: String, output: LocalNovelWriter): LocalNovelMetadata {
    require(zip.size() in 1..6_000) { "EPUB 内文件数量超出限制。" }
    val container = parseXml(zip.readEntry("META-INF/container.xml", 1024 * 1024))
    val packageLocation = container.documentElement.tags("rootfile").firstOrNull()?.getAttribute("full-path")
        ?.let { epubLink("", it)?.path } ?: error("EPUB 缺少书籍清单。")
    val pkg = parseXml(zip.readEntry(packageLocation, 2 * 1024 * 1024)).documentElement
    val manifest = pkg.tags("manifest").firstOrNull() ?: error("EPUB 缺少资源清单。")
    val items = manifest.tags("item").mapNotNull { element ->
        val id = element.getAttribute("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
        val path = epubLink(packageLocation, element.getAttribute("href"))?.path ?: return@mapNotNull null
        val properties = element.getAttribute("properties")
        id to EpubItem(path, element.getAttribute("media-type"),
            if (output.legacy) properties.split(' ') else properties.split(htmlWhitespace))
    }.toMap()
    val spine = pkg.tags("spine").firstOrNull() ?: error("EPUB 缺少阅读顺序。")
    val readingOrder = spine.tags("itemref").filter { it.getAttribute("linear") != "no" }
        .map { ref ->
            val item = items[ref.getAttribute("idref")] ?: error("EPUB 阅读顺序引用了缺失的章节。")
            require(item.type in setOf("application/xhtml+xml", "text/html")) { "EPUB 阅读顺序包含不支持的内容格式。" }
            item
        }.distinctBy(EpubItem::path)
    require(readingOrder.size in 1..5_000) { "EPUB 阅读顺序为空或过长。" }

    val metadata = pkg.tags("metadata").firstOrNull()
    val title = metadata?.tags("title")?.firstOrNull()?.textContent?.trim()?.ifBlank { null } ?: fallbackTitle
    val author = metadata?.tags("creator")?.map { it.textContent.trim() }?.filter(String::isNotEmpty)
        ?.joinToString("、").orEmpty()
    val summary = metadata?.tags("description")?.firstOrNull()?.textContent.orEmpty().trim()
    val toc = epubHeadings(zip, items.values.firstOrNull { "nav" in it.properties },
        items[spine.getAttribute("toc")] ?: items.values.firstOrNull {
            !output.legacy && it.type == "application/x-dtbncx+xml"
        }, output.legacy)
    val extracted = mutableMapOf<String, String?>()
    val rasterByType = mapOf("image/jpeg" to "jpg", "image/png" to "png", "image/gif" to "gif",
        "image/webp" to "webp", "image/avif" to "avif", "image/bmp" to "bmp")
    val resources = items.values.associateBy(EpubItem::path)
    suspend fun asset(path: String): String? {
        if (path in extracted) return extracted[path]
        val extension = resources[path]?.type?.let(rasterByType::get)
            ?: path.substringAfterLast('.', "").lowercase().let { if (it == "jpeg") "jpg" else it }
        val supported = extension in rasterByType.values
        val name = if (supported && zip.getEntry(path)?.isDirectory == false)
            output.image(zip.readEntry(path, 16 * 1024 * 1024), extension) else null
        extracted[path] = name
        return name
    }
    val coverPath = items.values.firstOrNull { "cover-image" in it.properties }?.path
        ?: metadata?.tags("meta")?.firstOrNull { it.getAttribute("name") == "cover" }
            ?.getAttribute("content")?.let { items[it]?.path }
    var cover = coverPath?.let { asset(it) }.orEmpty()

    var htmlBytes = 0L
    for ((index, item) in readingOrder.withIndex()) {
        currentCoroutineContext().ensureActive()
        val bytes = zip.readEntry(item.path, 8 * 1024 * 1024)
        htmlBytes += bytes.size
        require(htmlBytes <= 96L * 1024 * 1024) { "EPUB 章节内容超过导入大小限制。" }
        val document = Ksoup.parse(decodeXmlText(bytes))
        val headings = toc[item.path].orEmpty()
        val chapterTitle = headings.firstOrNull { it.anchor.isEmpty() }?.title
            ?: document.selectFirst("h1, h2, h3")?.text()?.trim()?.takeIf(String::isNotEmpty)
            ?: headings.firstOrNull()?.title ?: "第 ${index + 1} 节"
        renderEpubBody(document.body(), chapterTitle, headings, output) { raw ->
            epubLink(item.path, raw)?.path?.let { asset(it) }
        }
    }
    // EPUB 2 can designate a cover via an XHTML page in the guide. Resolve
    // only its local raster asset, after the spine so image IDs stay stable.
    if (!output.legacy && cover.isEmpty()) {
        val guidePath = pkg.tags("guide").firstOrNull()?.tags("reference")
            ?.firstOrNull { it.getAttribute("type").trim().equals("cover", ignoreCase = true) }
            ?.let { epubLink(packageLocation, it.getAttribute("href"))?.path }
        if (guidePath != null && zip.getEntry(guidePath)?.isDirectory == false) {
            val type = resources[guidePath]?.type
            val path = if (type == "application/xhtml+xml" || type == "text/html") {
                // A corrupt optional cover document does not invalidate an
                // already decoded spine. Cancellation still propagates.
                novelResult {
                    val page = Ksoup.parse(decodeXmlText(zip.readEntry(guidePath, 8 * 1024 * 1024)))
                    page.select("img, image").firstNotNullOfOrNull { image ->
                        val raw = image.attr("src").ifBlank { image.attr("href") }.ifBlank { image.attr("xlink:href") }
                        epubLink(guidePath, raw)?.path?.takeIf { resources[it]?.type?.let(rasterByType::containsKey) == true }
                    }
                }.getOrNull()
            } else guidePath
            cover = path?.takeIf { (zip.getEntry(it)?.size ?: 0L) in 1L..(16L * 1024 * 1024) }
                ?.let { asset(it) }.orEmpty()
        }
    }
    return LocalNovelMetadata(title, author, summary, cover)
}

private suspend fun epubHeadings(
    zip: ZipFile, nav: EpubItem?, ncx: EpubItem?, legacy: Boolean,
): Map<String, List<EpubHeading>> {
    val entries = mutableListOf<Pair<EpubLink, String>>()
    if (nav != null && zip.getEntry(nav.path)?.isDirectory == false) {
        val document = Ksoup.parse(decodeXmlText(zip.readEntry(nav.path, 2 * 1024 * 1024)))
        val toc = document.select("nav").firstOrNull { element ->
            val types = element.attr("epub:type")
            (if (legacy) types.split(' ') else types.split(htmlWhitespace)).contains("toc") ||
                element.attr("role") == "doc-toc"
        } ?: document.selectFirst("nav")
        if (toc != null) {
            for (link in toc.select("a[href]")) {
                val target = epubLink(nav.path, link.attr("href")) ?: continue
                val title = link.text().trim()
                if (title.isNotEmpty()) entries += target to title
            }
        }
    }
    if (entries.isEmpty() && ncx != null && zip.getEntry(ncx.path)?.isDirectory == false) {
        val table = parseXml(zip.readEntry(ncx.path, 2 * 1024 * 1024)).documentElement
        for (point in table.tags("navPoint")) {
            val children = point.childNodes.xmlElements()
            val target = children.firstOrNull { it.localName == "content" }?.getAttribute("src")
                ?.let { epubLink(ncx.path, it) } ?: continue
            val title = children.firstOrNull { it.localName == "navLabel" }?.textContent?.trim().orEmpty()
            if (title.isNotEmpty()) entries += target to title
        }
    }
    return entries.groupBy({ it.first.path }, { EpubHeading(it.first.anchor, it.second) })
}

private suspend fun renderEpubBody(
    body: Element,
    initialTitle: String,
    headings: List<EpubHeading>,
    output: LocalNovelWriter,
    resolveImage: suspend (String) -> String?,
) {
    val anchors = headings.asSequence().filter { it.anchor.isNotEmpty() }
        .distinctBy(EpubHeading::anchor).associate { it.anchor to it.title }
    val blocks = mutableListOf<NovelBlock>()
    val text = StringBuilder()
    var title = initialTitle
    fun flush() {
        val paragraph = text.toString().trim()
        if (paragraph.isNotEmpty()) blocks += NovelBlock.Text(paragraph)
        text.clear()
    }
    val context = currentCoroutineContext()
    var nodes = 0
    suspend fun visit(node: Node, depth: Int) {
        if (++nodes % 512 == 0) context.ensureActive()
        require(depth <= 128) { "EPUB 正文嵌套过深。" }
        when (node) {
            is TextNode -> text.append(node.getWholeText().replace(htmlWhitespace, " "))
            is Element -> {
                val tag = node.tagName().lowercase().substringAfter(':')
                if (tag in skippedTags || node.hasAttr("hidden")) return
                val anchor = node.id().ifBlank { node.attr("name") }
                anchors[anchor]?.let { chapterTitle ->
                    flush()
                    output.chapter(title, blocks)
                    blocks.clear()
                    title = chapterTitle
                }
                if (tag == "br" || tag == "hr") {
                    flush()
                    return
                }
                if (tag == "img" || tag == "image") {
                    flush()
                    val raw = node.attr("src").ifBlank { node.attr("href") }.ifBlank { node.attr("xlink:href") }
                    val asset = if (raw.isNotBlank()) resolveImage(raw) else null
                    if (asset != null) blocks += NovelBlock.Image(asset)
                    else if (raw.isNotBlank()) {
                        val alternative = node.attr("alt").trim().take(200).ifBlank { "插图不可用" }
                        blocks += NovelBlock.Text("［$alternative］")
                    }
                    return
                }
                val paragraph = tag in proseTags
                if (paragraph) flush()
                node.childNodes().forEach { visit(it, depth + 1) }
                if (paragraph) flush()
            }
        }
    }
    visit(body, 0)
    flush()
    output.chapter(title, blocks)
}

private fun epubLink(referrer: String, raw: String): EpubLink? {
    val address = raw.trim().takeIf { it.isNotEmpty() && it.none { c -> c < ' ' || c == '\\' } } ?: return null
    val uri = runCatching { URI(address.replace(" ", "%20")) }.getOrNull() ?: return null
    if (uri.isAbsolute || uri.rawAuthority != null || uri.rawQuery != null) return null
    val relative = uri.path ?: return null
    if (relative.startsWith('/') || relative.any { it < ' ' || it == '\\' }) return null
    if (relative.isEmpty()) return referrer.takeIf(String::isNotEmpty)?.let { EpubLink(it, uri.fragment.orEmpty()) }
    val parts = referrer.substringBeforeLast('/', "").split('/').filter(String::isNotEmpty).toMutableList()
    for (segment in relative.split('/')) {
        when (segment) {
            "", "." -> Unit
            ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
            else -> parts += segment
        }
    }
    if (parts.isEmpty()) return null
    return EpubLink(parts.joinToString("/"), uri.fragment.orEmpty())
}

private fun decodeXmlText(bytes: ByteArray): String = when {
    bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte() -> decodeNovelText(bytes, "UTF-16LE")
    bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte() -> decodeNovelText(bytes, "UTF-16BE")
    else -> decodeNovelText(bytes, "UTF-8")
}

private fun parseXml(bytes: ByteArray): org.w3c.dom.Document {
    val original = decodeXmlText(bytes)
    require(!original.contains("<!ENTITY", ignoreCase = true)) { "EPUB 中的 XML 含不受支持的实体。" }
    // Older NCX files declare an external DTD. Remove that declaration before parsing.
    val xml = original.replace(Regex("""<!DOCTYPE\s+[^\[>]*>""", RegexOption.IGNORE_CASE), "")
    require(!xml.contains("<!DOCTYPE", ignoreCase = true)) { "EPUB 中的 XML 含不受支持的文档类型声明。" }
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
    }
    val builder = factory.newDocumentBuilder()
    builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
    return builder.parse(InputSource(StringReader(xml)))
}

private fun XmlElement.tags(name: String): List<XmlElement> = getElementsByTagNameNS("*", name).xmlElements()
private fun NodeList.xmlElements(): List<XmlElement> = (0 until length).mapNotNull { item(it) as? XmlElement }

private suspend fun ZipFile.readEntry(path: String, limit: Int): ByteArray {
    val entry = getEntry(path)?.takeUnless { it.isDirectory } ?: error("EPUB 内容文件缺失。")
    require(entry.size <= limit) { "EPUB 内单个文件超过导入大小限制。" }
    val output = ByteArrayOutputStream(entry.size.coerceIn(0L, 64 * 1024L).toInt())
    val buffer = ByteArray(64 * 1024)
    val context = currentCoroutineContext()
    getInputStream(entry).use { input ->
        while (true) {
            context.ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size().toLong() + count <= limit) { "EPUB 内单个文件超过导入大小限制。" }
            output.write(buffer, 0, count)
        }
    }
    return output.toByteArray()
}
