package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.decodeUrlComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Decode each path component once. '+' is a literal filename character in a URL path. */
private fun mountSegments(url: String): List<String> {
    val path = url.substringAfter("://").substringAfter('/', "").removeSuffix("/")
    if (path.isEmpty()) return emptyList()
    return path.split('/').map { segment ->
        val decoded = runCatching { decodeUrlComponent(segment.replace("+", "%2B")) }.getOrNull()
            ?: throw IllegalArgumentException("网盘路径编码无效")
        require(decoded.isNotEmpty() && decoded != "." && decoded != ".." &&
            decoded.none { it.isISOControl() || it == '/' || it == '\\' || it == '\uFFFD' }) { "网盘路径编码无效" }
        decoded
    }
}

private data class MountedPath(val account: CloudAccount, val path: String, val specificity: Int)

/** Resolve a pasted DAV locator through the user's mount. Never send a request to the pasted URL. */
internal suspend fun CloudMedia.importMounted(detail: AnimeDetail, url: String): MediaAsset? =
    withContext(Dispatchers.Default) {
        val raw = url.trim()
        val target = raw.toHttpUrlOrNull()
        require(target != null && target.isHttps && raw.length <= 16_384 && target.username.isEmpty() &&
            target.password.isEmpty() && '@' !in raw.substringAfter("://").substringBefore('/') &&
            '?' !in raw && '#' !in raw) { "请使用不含授权信息或参数的 HTTPS 网盘地址" }
        val path = mountSegments(raw)
        val mount = accounts.accounts.value.filter { it.enabled && !it.kind.nativeApi }.mapNotNull { owner ->
            val base = owner.endpoint.toHttpUrlOrNull() ?: return@mapNotNull null
            if (!base.isHttps || target.host != base.host || target.port != base.port) return@mapNotNull null
            val dav = mountSegments(owner.endpoint)
            val site = dav.dropLast(1)
            // OpenList browser and raw file URLs refer to names in the same authorized DAV mount.
            val prefix = when {
                path.take(dav.size) == dav -> dav
                owner.kind != CloudKind.OPENLIST || path.take(site.size) != site -> return@mapNotNull null
                path.getOrNull(site.size) == "d" -> site + "d"
                else -> site
            }
            val scope = prefix + owner.root.split('/').filter(String::isNotEmpty)
            if (path.take(scope.size) != scope) return@mapNotNull null
            val relative = path.drop(prefix.size).joinToString("/", prefix = "/")
            MountedPath(owner, relative, scope.size)
        }.maxByOrNull { it.specificity } ?: throw IllegalArgumentException("此地址不在已授权的网盘目录中")
        val owner = mount.account
        val atRoot = mount.path == owner.root
        val directory = if (atRoot) owner.root else mount.path.substringBeforeLast('/').ifEmpty { "/" }
        val files = accounts.provider(owner.id).list(directory).files
        require(account(owner.id) == owner) { "网盘配置已变化，请重新导入" }
        val item = if (atRoot) null else {
            files.singleOrNull { it.accountId == owner.id && it.path == mount.path }
                ?: throw IllegalArgumentException("在网盘中未找到此文件或目录")
        }
        if (item == null || item.directory) {
            discovery.addFolder(detail, owner.id, mount.path)
            return@withContext null
        }
        require(item.isVideo) { "请选择视频文件或番剧目录" }
        val siblings = files.filter { it.accountId == owner.id && (it == item || it.isSubtitle) }
        DriveMatching(detail).match(siblings, emptySet()) { it == item }.single()
    }
