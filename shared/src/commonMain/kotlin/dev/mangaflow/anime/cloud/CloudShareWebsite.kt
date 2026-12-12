package dev.mangaflow.anime.cloud

import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull

internal class CloudShareWebsite(
    val provider: String,
    val url: String,
    val code: String,
    val identity: String,
) {
    val signInUrl: String
        get() = when (provider) {
            "夸克网盘" -> "https://pan.quark.cn/"
            "百度网盘" -> "https://pan.baidu.com/"
            "阿里云盘" -> "https://www.alipan.com/"
            "OneDrive" -> "https://onedrive.live.com/"
            else -> "https://" + url.toHttpUrlOrNull()?.host.orEmpty() + "/"
        }

    fun accountPage(address: String): Boolean {
        val page = address.toHttpUrlOrNull() ?: return false
        return when (page.host) {
            "pan.quark.cn" -> page.encodedPath.startsWith("/list/") || page.encodedPath == "/list" ||
                page.fragment?.startsWith("/list/") == true
            "pan.baidu.com" -> page.encodedPath.startsWith("/disk/")
            "www.alipan.com", "alipan.com" -> page.encodedPath.startsWith("/drive/")
            else -> false
        }
    }

    fun allows(address: String): Boolean {
        val host = address.toHttpUrlOrNull()?.host ?: return false
        val first = url.toHttpUrlOrNull()?.host ?: return false
        if (host == first) return true
        val domains = when (provider) {
            "夸克网盘" -> listOf("quark.cn", "account.myquark.cn")
            "百度网盘" -> listOf("pan.baidu.com", "yun.baidu.com", "passport.baidu.com", "wappass.baidu.com", "baidupcs.com")
            "阿里云盘" -> listOf("alipan.com", "aliyundrive.com", "passport.aliyun.com", "account.aliyun.com")
            "OneDrive" -> listOf("onedrive.live.com", "login.live.com", "microsoftonline.com", "sharepoint.com")
            "迅雷云盘" -> listOf("xunlei.com")
            "UC 网盘" -> listOf("drive.uc.cn", "account.uc.cn")
            "天翼云盘" -> listOf("cloud.189.cn", "e.189.cn")
            "移动云盘" -> listOf("yun.139.com", "passport.139.com")
            else -> return shareProviders[host] == provider
        }
        return domains.any { host == it || host.endsWith(".$it") }
    }
}

internal const val DefaultResourceDocument = "https://www.kdocs.cn/l/cnOBXUamMBJJ"

internal const val CLOUD_SHARE_SOURCE = "anime-cloud-share"

internal class SharedVideo(val url: String, val name: String, val headers: Map<String, String>, val file: CloudFile? = null)


private val shareProviders = mapOf(
    "pan.quark.cn" to "夸克网盘",
    "pan.baidu.com" to "百度网盘",
    "yun.baidu.com" to "百度网盘",
    "www.alipan.com" to "阿里云盘",
    "www.aliyundrive.com" to "阿里云盘",
    "alipan.com" to "阿里云盘",
    "aliyundrive.com" to "阿里云盘",
    "1drv.ms" to "OneDrive",
    "onedrive.live.com" to "OneDrive",
    "115.com" to "115",
    "115cdn.com" to "115",
    "anxia.com" to "115",
    "www.123pan.com" to "123 云盘",
    "123pan.com" to "123 云盘",
    "www.123912.com" to "123 云盘",
    "www.123pan.cn" to "123 云盘",
    "www.123684.com" to "123 云盘",
    "www.123865.com" to "123 云盘",
    "drive.uc.cn" to "UC 网盘",
    "cloud.189.cn" to "天翼云盘",
    "pan.xunlei.com" to "迅雷云盘",
    "yun.139.com" to "移动云盘",
)

internal fun ShareHint.resolveWebsite(): CloudShareWebsite? {
    val address = url.toHttpUrlOrNull() ?: return null
    if (!address.isHttps || address.port != 443 || address.username.isNotEmpty() || address.password.isNotEmpty() ||
        address.encodedPath == "/" || '@' in url.substringAfter("://").substringBefore('/')) return null
    val provider = shareProviders[address.host] ?: return null
    if (address.host in documentShareHosts && !isDocumentShare(url)) return null
    val accessCode = code.ifBlank { address.queryParameter("pwd").orEmpty() }.takeIf { it.length in 1..32 && it.all { char -> char in '0'..'9' || char in 'A'..'Z' || char in 'a'..'z' } }
        .orEmpty()
    val link = if (accessCode.isNotEmpty() && address.host in setOf("pan.baidu.com", "pan.quark.cn") &&
        address.queryParameter("pwd").isNullOrBlank()) address.newBuilder().setQueryParameter("pwd", accessCode).build()
        else address
    val identity = when {
        address.encodedPath.startsWith("/s/") -> "$provider/${address.encodedPath.trimEnd('/')}"
        // In mobile-drive shareweb links the share identifier lives in the fragment.
        address.host == "yun.139.com" && address.fragment?.startsWith("/w/i/") == true ->
            "$provider/${address.fragment?.substringBefore('?')?.trimEnd('/')}"
        else -> address.newBuilder().removeAllQueryParameters("pwd").fragment(null).build().toString()
    }
    return CloudShareWebsite(provider, link.toString(), accessCode, identity)
}
