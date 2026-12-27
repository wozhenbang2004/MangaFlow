package dev.mangaflow.anime.cloud

import okhttp3.HttpUrl
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory

internal const val DAV_PROPERTIES = """<?xml version="1.0" encoding="UTF-8"?>
<D:propfind xmlns:D="DAV:"><D:prop>
<D:resourcetype/><D:getcontentlength/><D:getcontenttype/><D:getetag/><D:getlastmodified/>
<D:quota-available-bytes/><D:quota-used-bytes/>
</D:prop></D:propfind>"""

internal fun davPath(value: String): String {
    val parts = value.split('/').filter(String::isNotEmpty)
    require(parts.all(::validPart)) { "网盘目录包含无效路径。" }
    return parts.joinToString("/", prefix = "/")
}

private fun validPart(value: String): Boolean = value.isNotEmpty() && value != "." && value != ".." &&
    value.none { it == '/' || it == '\\' || it.isISOControl() }

internal fun String.underRoot(root: String): Boolean =
    root == "/" || this == root || startsWith("$root/")

internal class DavListing(val item: CloudFile, val children: CloudDirectory)

/** A DAV href identifies one immediate member. Never use an href as a new request origin. */
internal fun davListing(bytes: ByteArray, accountId: String, requested: HttpUrl, path: String): DavListing {
    val xml = bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
    // Android's parser does not implement all of the desktop JAXP feature switches.
    // Parse characters (not bytes) so the XML prologue cannot switch encodings.
    require("<!DOCTYPE" !in xml)
    val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
    val base = requested.pathSegments.dropLastWhile(String::isEmpty)
    var current: CloudFile? = null
    var available: Long? = null
    var used: Long? = null
    val children = linkedMapOf<String, CloudFile>()
    parser.parse(InputSource(StringReader(xml)), object : DefaultHandler() {
        private val stack = ArrayList<String>()
        private val text = StringBuilder()
        private var href = ""
        private var success = false
        private val props = mutableMapOf<String, String>()
        private val group = mutableMapOf<String, String>()

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
            throw SAXException("不支持外部实体")

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            require(stack.size < 32)
            val tag = if (uri == "DAV:") localName else ""
            stack.add(tag)
            text.clear()
            when {
                stack.size == 1 -> require(tag == "multistatus")
                stack.size == 2 && tag == "response" -> { href = ""; props.clear() }
                stack.size == 3 && tag == "propstat" -> { success = false; group.clear() }
                stack.size == 6 && tag == "collection" && stack[4] == "resourcetype" ->
                    group["collection"] = "true"
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.append(ch, start, length)
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            val tag = stack.removeAt(stack.lastIndex)
            when {
                stack.size == 2 && tag == "href" -> href = text.toString().trim()
                stack.size == 4 && stack[3] == "prop" && tag.isNotEmpty() -> group[tag] = text.toString().trim()
                stack.size == 3 && tag == "status" -> success =
                    text.toString().trim().substringAfter(' ').trimStart().substringBefore(' ') == "200"
                stack.size == 2 && tag == "propstat" && success -> props.putAll(group)
                stack.size == 1 && tag == "response" && href.isNotBlank() && props.isNotEmpty() -> emit()
            }
            text.clear()
        }

        private fun emit() {
            val url = requested.resolve(href) ?: return
            if (!url.isHttps || url.host != requested.host || url.port != requested.port ||
                url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) return
            val parts = url.pathSegments.dropLastWhile(String::isEmpty)
            if (parts.size !in base.size..base.size + 1 || parts.take(base.size) != base) return
            val self = parts.size == base.size
            val name = if (self) path else {
                val child = parts.last().takeIf(::validPart) ?: return
                path.trimEnd('/') + "/" + child
            }
            val folder = "collection" in props || ("resourcetype" !in props && url.encodedPath.endsWith('/'))
            fun size(key: String) = props[key]?.toLongOrNull()?.takeIf { it >= 0 }
            val version = props["getetag"]?.takeIf(String::isNotBlank) ?: props["getlastmodified"].orEmpty()
            val file = CloudFile(accountId, name, folder, size("getcontentlength"), version,
                props["getcontenttype"]?.substringBefore(';')?.trim()?.takeIf(String::isNotBlank))
            if (self) {
                current = file
                available = size("quota-available-bytes")
                used = size("quota-used-bytes")
            } else {
                // A single path must not silently acquire a different size or validator
                // depending on the order of otherwise identical DAV responses.
                require(children[name]?.let { it == file } != false)
                children[name] = file
            }
        }
    })
    return DavListing(requireNotNull(current), CloudDirectory(children.values.toList(), available, used))
}
