package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.anime.sources.text
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrl

internal fun nativeCapabilities(account: CloudAccount): Set<CloudCapability> = buildSet {
    if (account.kind == CloudKind.PAN123 || account.kind == CloudKind.ONEDRIVE) add(CloudCapability.REMOTE_IMPORT)
    addAll(davCapabilities(copy = account.kind == CloudKind.PAN115, quota = true))
    // 123's search ignores parentFileId. Never run a global query for a restricted mount.
    if (account.kind != CloudKind.ONEDRIVE && (account.root == "/" || account.kind == CloudKind.PAN115 || account.kind == CloudKind.BAIDU))
        add(CloudCapability.SEARCH)
    if (account.kind == CloudKind.PAN115 || account.kind == CloudKind.ALIPAN) add(CloudCapability.TRANSCODE)
}

/** Open API locators are reacquired by file ID; no authorized URL, pick code or bearer is cached in CloudFile. */
internal class OpenDrive(
    private val context: PlatformContext,
    private val account: CloudAccount,
    private val session: OpenSession,
    private val token: suspend (NetworkClient, String?) -> String,
) : NativeMediaDrive, CloudSearchProvider, CloudTranscodeProvider, CloudCopyProvider, CloudRemoteImportProvider {
    init { require(account.kind == CloudKind.PAN115 || account.kind == CloudKind.PAN123) }
    private val is115 = account.kind == CloudKind.PAN115
    override val capabilities = nativeCapabilities(account)

    private suspend fun NetworkClient.api(path: String, vararg args: Pair<String, String>) =
        session.request(this, account.kind, path, { rejected -> token(this, rejected) }, *args)

    private suspend fun NetworkClient.owner(): JSONObject =
        api(if (is115) "/open/user/info" else "/api/v1/user/info").getJSONObject("data")

    override suspend fun connect(): String = openExchange(context) { client ->
        val uid = client.owner().getString(if (is115) "user_id" else "uid")
        check(uid.isNotBlank()) { "网盘未返回用户信息" }
        client.page(client.folder(account.root), null, null)
        if (account.importDir.isNotEmpty() && account.importDir != account.root) client.folder(account.importDir)
        uid
    }

    private fun path(value: String): String = davPath(value).also {
        require(it == value && it.underRoot(account.root) && (!is115 || '>' !in it)) { "文件不在已授权的目录中" }
    }

    // Both APIs use 64-bit IDs. Retain them as strings even when encoded as numbers.
    private class Node(
        val id: String, val name: String, val directory: Boolean, val parent: String,
        val digest: String, val size: Long?, val pick: String
    ) {
        fun cloud(account: CloudAccount, folder: String): CloudFile {
            val full = folder.trimEnd('/') + "/" + name
            return CloudFile(account.id, full, directory, size, "$id:$digest")
        }
    }

    private fun node(row: JSONObject): Node? {
        val directory: Boolean
        val id: String
        val name: String
        val parent: String
        val digest: String
        val size: Long?
        if (is115) {
            if (row.text("aid", "area_id").let { it.isNotBlank() && it != "1" } ||
                row.optInt("is_private") == 1 || row.optInt("isp") == 1) return null
            directory = row.text("fc", "file_category") == "0"
            if (!directory && row.optString("fta").let { it.isNotBlank() && it != "1" }) return null
            id = row.text("fid", "file_id")
            name = row.optString("fn", row.optString("file_name"))
            parent = row.text("pid", "parent_id")
            digest = row.text("sha1", "uet", "utime", "user_utime").lowercase()
            size = row.text("fs", "size_byte", "file_size").toLongOrNull()
        } else {
            if (row.optInt("trashed") != 0 || row.optInt("status") > 100 || row.optInt("punishFlag") > 0) return null
            directory = row.optInt("type") == 1
            id = row.text("fileId", "fileID")
            name = row.optString("filename")
            parent = row.text("parentFileId", "parentFileID")
            digest = row.text("etag", "createAt").lowercase()
            size = row.optLong("size", -1L).takeIf { it >= 0 }
        }
        if (id.isBlank() || name.isEmpty() || name == "." || name == ".." ||
            name.any { it == '/' || it == '\\' || it.isISOControl() }) return null
        return Node(id, name, directory, parent, digest, size, row.text("pc", "pick_code"))
    }

    private class Page(val entries: List<Node>, val next: String?)

    private suspend fun NetworkClient.page(parent: String, cursor: String?, query: String?): Page {
        if (is115) {
            val offset = cursor?.toInt() ?: 0
            val args = mutableListOf("cid" to parent, "offset" to offset.toString(), "limit" to "200")
            if (query != null) args += "search_value" to query
            else args += listOf("show_dir" to "1", "cur" to "1", "o" to "file_name", "asc" to "1", "custom_order" to "1")
            val row = api(if (query == null) "/open/ufile/files" else "/open/ufile/search", *args.toTypedArray())
            if (row.optLong("count", -1L) == 0L) return Page(emptyList(), null)
            val rows = row.getJSONArray("data")
            val end = offset + rows.length()
            val next = if (rows.length() > 0 && end < row.getLong("count")) end.toString() else null
            return Page(rows.objects().mapNotNull(::node), next)
        }
        val args = mutableListOf("parentFileId" to parent, "limit" to "100")
        if (cursor != null) args += "lastFileId" to cursor
        if (query != null) args += listOf("searchData" to query, "searchMode" to "0")
        val row = api("/api/v2/file/list", *args.toTypedArray()).getJSONObject("data")
        return Page(row.getJSONArray("fileList").objects().mapNotNull(::node),
            row.getString("lastFileId").takeUnless { it == "-1" })
    }

    private suspend fun NetworkClient.contents(parent: String, name: String? = null): List<Node> {
        val entries = mutableListOf<Node>()
        var cursor: String? = null
        val seen = mutableSetOf<String>()
        do {
            currentCoroutineContext().ensureActive()
            val page = page(parent, cursor, null)
            for (entry in page.entries) {
                if (entry.parent != parent) continue
                if (name == null) entries += entry
                else if (entry.name == name) return listOf(entry)
            }
            cursor = page.next
            check(cursor == null || seen.add(cursor) && seen.size < 500) { "目录分页异常或文件过多，请缩小目录范围" }
        } while (cursor != null)
        return entries
    }

    // 115 may wrap a single result in an array for lookups by path.
    private suspend fun NetworkClient.info115(key: String, value: String): JSONObject {
        val result = api("/open/folder/get_info", key to value)
        return result.optJSONObject("data") ?: result.optJSONArray("data")?.objects()?.singleOrNull()
            ?: error("115 未找到唯一的文件或目录，请刷新后重新选择")
    }

    private suspend fun NetworkClient.folder(value: String): String {
        val safe = path(value)
        if (safe == "/") return "0"
        if (is115) {
            val data = info115("path", safe)
            check(data.optInt("file_category", -1) == 0) { "115 目录不存在" }
            return data.getString("file_id")
        }
        var id = "0"
        for (part in safe.drop(1).split('/')) {
            id = contents(id, part).singleOrNull()?.takeIf { it.directory }?.id
                ?: error("123 云盘目录不存在，请重新选择目录")
        }
        return id
    }

    override suspend fun list(path: String): CloudDirectory = openExchange(context) { client ->
        val rows = client.contents(client.folder(path)).map { it.cloud(account, path) }.distinctBy { it.key }
        if (path != account.root) return@openExchange CloudDirectory(rows)
        val user = try { client.owner() }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (expired: DriveAuthRequired) { throw expired }
        catch (_: Exception) { return@openExchange CloudDirectory(rows) }
        if (is115) {
            val space = user.optJSONObject("rt_space_info")
            CloudDirectory(rows, space?.optJSONObject("all_remain")?.optLong("size"),
                space?.optJSONObject("all_use")?.optLong("size"))
        } else {
            val used = user.optString("spaceUsed").toLongOrNull()
            val total = user.optString("spacePermanent").toLongOrNull()?.plus(user.optLong("spaceTemp"))
            CloudDirectory(rows, if (used == null || total == null) null else (total - used).coerceAtLeast(0L), used)
        }
    }

    private suspend fun NetworkClient.detail(id: String): JSONObject = if (is115)
        info115("file_id", id)
    else api("/api/v1/file/detail", "fileID" to id).getJSONObject("data")

    /** Resolve search hits to readable paths. Search results are hints, never a playback grant. */
    override suspend fun searchFolders(query: String): List<String> {
        if (CloudCapability.SEARCH !in capabilities || query.isBlank()) return emptyList()
        return openExchange(context) { client ->
            val matches = client.page(client.folder(account.root), null, query.trim())
            val ids = matches.entries.map { if (it.directory) it.id else it.parent }.filter(String::isNotBlank).distinct()
            val locations = mutableMapOf("0" to "/")
            suspend fun locate(id: String, depth: Int = 0): String? {
                locations[id]?.let { return it }
                if (id.isBlank() || depth > 20) return null
                val detail = client.detail(id)
                val directory = node(detail)?.takeIf { it.id == id && it.directory } ?: return null
                val parent = if (is115) {
                    val parts = detail.optJSONArray("paths")?.objects().orEmpty()
                        .filter { it.text("file_id") !in setOf("0", id) }.map { it.getString("file_name") }
                    parts.joinToString("/", prefix = "/")
                } else locate(directory.parent, depth + 1) ?: return null
                val full = parent.trimEnd('/') + "/" + directory.name
                locations[id] = full
                return full
            }
            ids.take(12).mapNotNull { locate(it) }.filter { it.underRoot(account.root) }
        }
    }

    /** A bounded metadata walk avoids paging every sibling at every level just to refresh a ticket. */
    private suspend fun NetworkClient.matchesPath(directory: String, parent: String): Boolean {
        var id = parent
        for (name in directory.split('/').asReversed().filter(String::isNotEmpty)) {
            if (id == "0" || id.isBlank()) return false
            val directoryEntry = node(detail(id)) ?: return false
            if (!directoryEntry.directory || directoryEntry.name != name || directoryEntry.id != id) return false
            id = directoryEntry.parent
        }
        return id == "0"
    }

    private suspend fun NetworkClient.current(file: CloudFile): Node {
        require(file.accountId == account.id && !file.directory) { "请重新选择当前账号的文件" }
        val directory = path(file.path).substringBeforeLast('/').ifEmpty { "/" }
        val item = if (is115) {
            val detail = info115("path", file.path)
            node(detail)
        } else {
            val id = file.version.substringBefore(':')
            val entry = node(detail(id))
            entry?.takeIf { matchesPath(directory, it.parent) }
        }
        check(item != null && !item.directory && item.name == file.name &&
            file.version == "${item.id}:${item.digest}" &&
            (file.size == null || item.size == null || item.size == file.size)) { "网盘文件已更新，请刷新目录后重新选择" }
        if (is115) check(item.pick.isNotBlank()) { "115 未返回文件读取权限" }
        return item
    }

    private suspend fun NetworkClient.link(item: Node): String {
        if (!is115) return api("/api/v1/file/download_info", "fileId" to item.id)
            .getJSONObject("data").getString("downloadUrl")
        val row = api("/open/ufile/downurl", "pick_code" to item.pick).getJSONObject("data").getJSONObject(item.id)
        check(row.optString("sha1").let { it.isBlank() || it.equals(item.digest, ignoreCase = true) } &&
            (item.size == null || row.optLong("file_size", item.size) == item.size)) {
            "115 下载版本与目录不一致，请刷新后重选"
        }
        return row.getJSONObject("url").getString("url")
    }

    private fun https(value: String) = animeMediaUrl(value).also {
        check(it.isHttps) { "服务商没有返回可用的 HTTPS 媒体地址" }
    }.toString()

    override suspend fun open(file: CloudFile): MediaAccessSession = openExchange(context) { client ->
        require(file.isVideo)
        val url = https(client.link(client.current(file))).toHttpUrl()
        // A CDN receives only the same public client name used when obtaining the grant.
        DavRequest(account.id, url, null, client, OPEN_AGENT).original(url, file, mapOf("User-Agent" to OPEN_AGENT))
    }

    override suspend fun subtitle(file: CloudFile): MediaAccessSession = openExchange(context) { client ->
        require(file.isSubtitle)
        MediaAccessSession(file, https(client.link(client.current(file))), mapOf("User-Agent" to OPEN_AGENT), false)
    }

    // The service returns a SHA-1 per file. Its ID changes on copy, so compare both size and content.
    private fun same115File(source: Node, target: Node): Boolean =
        !target.directory && target.name == source.name && target.size != null && source.size == target.size &&
            source.digest.length == 40 && source.digest == target.digest

    override suspend fun sameContent(file: CloudFile, target: CloudFile): Boolean {
        if (!is115 || target.directory || file.size == null || file.size != target.size) return false
        return openExchange(context) { client -> same115File(client.current(file), client.current(target)) }
    }

    override suspend fun copy(file: CloudFile, directory: String): CloudFile = openExchange(context) { client ->
        require(is115 && directory == account.importDir && directory.isNotBlank()) { "请先选择 115 转存目录" }
        val source = client.current(file)
        require(source.digest.length == 40 && source.size != null) { "115 未提供完整文件校验信息" }
        val destination = client.folder(directory)
        // The import journal serializes copies. Refuse duplicates on the server as well.
        client.api("/open/ufile/copy", "pid" to destination, "file_id" to source.id, "no_dupli" to "1")
        val result = client.contents(destination, source.name).singleOrNull()
        check(result != null && same115File(source, result)) {
            "115 已接收转存请求，暂未确认目标文件，请稍后重新核对"
        }
        result.cloud(account, directory)
    }

    override suspend fun inspectRemote(url: String): RemoteMedia = openExchange(context) { client ->
        require(!is115 && account.importDir.isNotBlank() && account.importDir != "/") {
            "请为 123 云盘选择非根转存目录"
        }
        inspectVideoLink(client, account, url)
    }

    override suspend fun startRemote(media: RemoteMedia, beforeWrite: () -> Unit): RemoteImportTask = openExchange(context) { client ->
        require(!is115 && media.accountId == account.id && media.directory == account.importDir &&
            media.directory.isNotBlank() && media.directory != "/") { "转存账号或目录已更改，请重新确认" }
        val target = client.folder(media.directory)
        check(client.contents(target, media.fileName).isEmpty()) { "转存目录已存在同名文件，请从目录选择或更换目录" }
        val current = inspectVideoLink(client, account, media.url)
        check(current.proof == media.proof && current.fileName == media.fileName && current.size == media.size &&
            current.host == media.host) { "视频直链发生变化，请重新确认" }
        beforeWrite()
        val data = client.api("/api/v1/offline/download", "url" to current.url,
            "fileName" to current.fileName, "dirID" to target).getJSONObject("data")
        val task = data.getLong("taskID")
        check(task > 0) { "123 云盘没有返回有效任务号，请先核对转存目录" }
        RemoteImportTask(account.id, task.toString(), current.directory, current.fileName, current.size, target, current.proof)
    }

    override suspend fun pollRemote(task: RemoteImportTask): RemoteImportProgress = openExchange(context) { client ->
        require(!is115 && task.accountId == account.id && task.directory == account.importDir &&
            task.directory.isNotBlank() && task.id.toLongOrNull()?.let { it > 0 } == true) {
            "请使用发起转存的 123 云盘账号与目录"
        }
        val data = client.api("/api/v1/offline/download/process", "taskID" to task.id).getJSONObject("data")
        val percent = data.optDouble("process").takeIf { it.isFinite() && it in 0.0..100.0 }
        when (data.getInt("status")) {
            0, 3 -> RemoteImportProgress(percent)
            1 -> throw RemoteImportRejected("123 云盘云下载失败，请检查链接和授权")
            2 -> {
                check(client.folder(task.directory) == task.directoryId) { "转存目录已更改，请重新选择文件" }
                val item = client.contents(task.directoryId, task.fileName).singleOrNull()
                    ?: return@openExchange RemoteImportProgress(percent)
                check(!item.directory && item.size == task.size && item.digest.isNotBlank() && task.proof.isNotBlank()) {
                    "123 云盘返回的文件与确认时不符，请手动核对"
                }
                val (size, proof) = client.videoSample(https(client.link(item)).toHttpUrl(),
                    item.name.substringAfterLast('.').lowercase(), followCdn = true)
                check(size == task.size && proof == task.proof) { "转存后的视频与授权时不一致，请手动核对" }
                RemoteImportProgress(100.0, item.cloud(account, task.directory))
            }
            else -> error("123 云盘任务状态未知，请稍后重新核对")
        }
    }

    override suspend fun transcode(file: CloudFile): MediaAccessSession = openExchange(context) { client ->
        require(is115 && file.isVideo) { "此账号不支持服务商转码" }
        val item = client.current(file)
        val data = client.api("/open/video/play", "pick_code" to item.pick).getJSONObject("data")
        check(data.getString("file_id") == item.id) { "115 视频已变化，请重新选择" }
        val variant = data.optJSONArray("video_url")?.objects().orEmpty()
            .filter { it.optInt("definition") in 1..5 && it.optInt("definition_n") != 100 &&
                it.optString("url").startsWith("https://", ignoreCase = true) }
            .maxWithOrNull(compareBy<JSONObject> { it.optInt("height") }.thenBy { it.optInt("definition") }) ?: error("115 暂无已授权的 HTTPS 转码版本，请改用原文件")
        val height = variant.optInt("height")
        val title = if (height > 0) "${height}p" else ""
        MediaAccessSession(file, https(variant.getString("url")), mapOf("User-Agent" to OPEN_AGENT),
            seekable = true, mimeType = "application/x-mpegURL", label = title,
            rendition = "115:${variant.getInt("definition")}:$height")
    }
}
