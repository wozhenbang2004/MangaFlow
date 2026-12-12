package dev.mangaflow.anime.cloud

import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull

private val authority = Regex("""^https://[a-z0-9.-]+(?::443)?(?:[/?#]|$)""", RegexOption.IGNORE_CASE)

private fun documentUrl(url: String): HttpUrl? {
    if (url.length > 4096 || !authority.containsMatchIn(url) || url.any { it.isWhitespace() }) return null
    return url.toHttpUrlOrNull()?.takeIf { it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() }
}

private fun String.documentSite() = this == "kdocs.cn" || endsWith(".kdocs.cn") ||
    this == "docs.wps.cn" || this == "docs.wps.com" || this == "drive.wps.cn" || this == "www.wps.cn"

internal fun isDocumentNavigation(url: String): Boolean {
    val host = documentUrl(url)?.host ?: return false
    return host.documentSite() || host == "account.wps.cn" || host == "account.wps.com" || host == "passport.wps.cn"
}

private val documentPath = Regex("""^/(?:l|p|s|d|w|wo/sl|office|doc|document|sheet|word)/[^/]+""")

internal fun isDocumentPage(url: String): Boolean {
    val page = documentUrl(url) ?: return false
    return page.host.documentSite() && documentPath.containsMatchIn(page.encodedPath)
}

/** Keep a second document opened inside the first one out of its saved index. */
internal class DocumentOrigin(original: String, private val automatic: Boolean = false) {
    private val initial = path(original)
    @kotlin.concurrent.Volatile private var resolved: String? = null

    private fun path(url: String) = documentUrl(url)?.encodedPath?.trimEnd('/')

    fun allows(url: String): Boolean {
        if (!isDocumentNavigation(url)) return false
        if (!isDocumentPage(url)) return true
        val target = path(url) ?: return false
        if (target == initial || target == resolved) return true
        // A share can resolve to an editor route during the initial redirect.
        return resolved == null && !target.startsWith("/l/") &&
            target.substringBeforeLast('/') != initial?.substringBeforeLast('/')
    }

    fun loaded(url: String): Boolean {
        if (!allows(url) || !isDocumentPage(url)) return false
        // The short share can finish loading before its editor route is mounted.
        // Reserve the one redirect for that route, not the original address.
        if (resolved == null) resolved = path(url)?.takeUnless { automatic && it == initial }
        return true
    }
}

// Being a share only qualifies a row for the index. The existing transfer routes decide what can be imported.
internal val documentShareHosts = setOf(
    "pan.quark.cn", "drive.uc.cn", "pan.baidu.com", "yun.baidu.com",
    "www.aliyundrive.com", "aliyundrive.com", "www.alipan.com", "alipan.com",
    "115.com", "115cdn.com", "anxia.com", "www.123pan.com", "123pan.com", "www.123pan.cn",
    "www.123865.com", "www.123684.com", "www.123912.com", "cloud.189.cn", "1drv.ms", "onedrive.live.com"
)
// These two providers also have non-share website routes. Limit document imports to
// public share paths without restricting the separate website navigation flow.
internal val documentCaptureHosts = documentShareHosts + setOf("pan.xunlei.com", "yun.139.com")
private val sharePath = Regex("""^/s/[a-zA-Z0-9_-]+(?:/|$)""")

internal fun isDocumentShare(url: String): Boolean {
    val link = documentUrl(url) ?: return false
    if (link.host !in documentCaptureHosts) return false
    return when (link.host) {
        "yun.139.com" -> link.encodedPath.startsWith("/q/") || link.encodedPath.startsWith("/w/i/") ||
            (link.encodedPath.startsWith("/shareweb") && link.fragment?.startsWith("/w/i/") == true) ||
            sharePath.containsMatchIn(link.encodedPath)
        "1drv.ms" -> link.encodedPath.length > 1
        "onedrive.live.com" -> link.encodedPath.startsWith("/redir") || link.encodedPath.startsWith("/:") ||
            link.queryParameterNames.any { it == "id" || it == "resid" || it == "cid" }
        "pan.baidu.com", "yun.baidu.com" -> sharePath.containsMatchIn(link.encodedPath) ||
            (link.encodedPath == "/share/init" && !link.queryParameter("surl").isNullOrBlank())
        "cloud.189.cn" -> link.encodedPath.startsWith("/t/") || !link.queryParameter("code").isNullOrBlank()
        else -> sharePath.containsMatchIn(link.encodedPath)
    }
}

internal const val DOCUMENT_LINK_LIMIT = 2000
internal const val DOCUMENT_ADDRESS = """https://[^\s<>"“”【】。；，,、）)\]]+"""
internal const val DOCUMENT_CODE = """(?:提取码|访问码|密碼|密码)\s*[:：]?\s*([a-zA-Z0-9]{1,32})(?![a-zA-Z0-9])"""
internal const val DOCUMENT_SEASON = """(20\d\d)\s*[年☆·./-]\s*(1[0-2]|0?[1-9])\s*月(?:新番|番剧|番)"""
internal const val DOCUMENT_GENERIC = """^(?:点击|打开|查看|下载|夸克|百度|阿里|迅雷|移动|天翼|UC|115|123|云|网盘|分享|链接|地址|直达|资源|盘|[：:\s|｜/（）()【】\[\]])+$"""
private val typographySpace = Regex("""[\u00a0\u2000-\u200b\u3000]""")
private val address = Regex(DOCUMENT_ADDRESS, RegexOption.IGNORE_CASE)
private val season = Regex(DOCUMENT_SEASON)
private val extraction = Regex(DOCUMENT_CODE)
private val codeColumn = Regex("""^[\t,， ]+[" ]*([a-zA-Z0-9]{4,8})[" ]*$""")
private val genericTitle = Regex(DOCUMENT_GENERIC, RegexOption.IGNORE_CASE)

/** Text pasted by the reader, including cells copied together or a URL on the line below its title. */
internal fun pastedDocumentShares(text: String): List<ShareHint> {
    val rows = mutableListOf<ShareHint>()
    var section = "金山文档"
    var previous = ""
    var codeMayFollow = false
    for (raw in text.take(1_000_000).lineSequence()) {
        if (rows.size >= DOCUMENT_LINK_LIMIT) break
        val line = raw.trim().take(8192).replace(typographySpace, " ")
        if (line.isEmpty()) continue
        val matches = address.findAll(line).toList()
        if (matches.isEmpty()) {
            val code = extraction.find(line)?.groupValues?.get(1)
            val heading = season.find(line)?.groupValues
            if (heading != null) section = "${heading[1]}年${heading[2].toInt()}月"
            if (codeMayFollow && code != null) {
                val last = rows.last()
                if (last.code.isBlank()) rows[rows.lastIndex] = ShareHint(last.type, last.label, last.url, code)
            }
            previous = if (code != null || heading != null) "" else line.take(150)
            codeMayFollow = false
            continue
        }
        codeMayFollow = false
        var rowTitle = previous
        for ((i, match) in matches.withIndex()) {
            if (rows.size >= DOCUMENT_LINK_LIMIT) break
            val url = match.value
            if (!isDocumentShare(url)) continue
            val start = matches.getOrNull(i - 1)?.range?.last?.plus(1) ?: 0
            val end = matches.getOrNull(i + 1)?.range?.first ?: line.length
            val label = line.substring(start, match.range.first).replace(extraction, "")
                .trim(' ', '\t', ',', '，', '"', '✨', '：', ':').take(150).takeUnless { genericTitle.matches(it) }
                .orEmpty().ifBlank { rowTitle }.trimStart('✨', ' ')
            if (label.isNotBlank()) rowTitle = label
            val tail = line.substring(match.range.last + 1, end).trimStart('"')
            val code = extraction.find(tail)?.groupValues?.get(1) ?: codeColumn.find(tail)?.groupValues?.get(1)
                ?: if (matches.size == 1) extraction.find(line)?.groupValues?.get(1) else null
            val hint = manualShare(label, url, code.orEmpty())
            rows.add(ShareHint(section, hint.label, hint.url, hint.code))
            codeMayFollow = matches.size == 1
        }
        previous = ""
    }
    return rows
}
