package dev.mangaflow.anime.cloud

import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull

internal class CloudShareWebsite(
    val provider: String,
    val url: String,
    val code: String,
) {
    fun allows(address: String): Boolean {
        val host = address.toHttpUrlOrNull()?.host ?: return false
        val first = url.toHttpUrlOrNull()?.host ?: return false
        if (host == first) return true
        val domains = when (provider) {
            "夸克网盘" -> listOf("quark.cn")
            "百度网盘" -> listOf("pan.baidu.com", "yun.baidu.com", "passport.baidu.com", "wappass.baidu.com", "baidupcs.com")
            "阿里云盘" -> listOf("alipan.com", "aliyundrive.com", "passport.aliyun.com", "account.aliyun.com")
            "OneDrive" -> listOf("onedrive.live.com", "login.live.com", "microsoftonline.com", "sharepoint.com")
            else -> return shareProviders[host] == provider
        }
        return domains.any { host == it || host.endsWith(".$it") }
    }
}

internal const val DefaultResourceDocument = "https://www.kdocs.cn/l/cnOBXUamMBJJ"

internal const val CLOUD_SHARE_SOURCE = "anime-cloud-share"

internal class SharedVideo(val url: String, val name: String, val headers: Map<String, String>)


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

internal val ShareHint.website: CloudShareWebsite?
    get() {
        val address = url.toHttpUrlOrNull() ?: return null
        if (!address.isHttps || address.port != 443 || address.username.isNotEmpty() || address.password.isNotEmpty() ||
            address.encodedPath == "/" || '@' in url.substringAfter("://").substringBefore('/')) return null
        val provider = shareProviders[address.host] ?: return null
        if (address.host in documentShareHosts && !isDocumentShare(url)) return null
        val accessCode = code.takeIf { it.length in 1..32 && it.all { char -> char in '0'..'9' || char in 'A'..'Z' || char in 'a'..'z' } }
            .orEmpty()
        val link = if (accessCode.isNotEmpty() && address.host in setOf("pan.baidu.com", "pan.quark.cn") &&
            address.queryParameter("pwd").isNullOrBlank()) address.newBuilder().setQueryParameter("pwd", accessCode).build()
            else address
        return CloudShareWebsite(provider, link.toString(), accessCode)
    }
