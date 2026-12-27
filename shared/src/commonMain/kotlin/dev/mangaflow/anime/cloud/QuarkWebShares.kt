package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

private const val PageSize = 50
private const val ImportPath = "/漫流"
private val fileIdPattern = Regex("[A-Za-z0-9_-]{1,128}")

internal class QuarkShareEntry(val id: String, val parent: String, val page: Int, val name: String,
    val directory: Boolean, val size: Long?, val stamp: String, internal val shareKey: String) {
    val video get() = CloudFile("", name, directory).isVideo
}

internal class QuarkSharePage(val entries: List<QuarkShareEntry>, val hasMore: Boolean)

/** Quark's Web drive APIs, using only the user's authorized account for writes and media tickets. */
internal class QuarkWebShares(context: PlatformContext) {
    val auth = QuarkWebAuth(context)
    private val copies by lazy { preferences(context, "anime_quark_share_receipts") }

    suspend fun list(link: QuarkLink, parent: String, page: Int): QuarkSharePage = auth.useSession { session ->
        val share = shareToken(link, session)
        directory(link, share, parent, page, session)
    }

    suspend fun video(link: QuarkLink, entry: QuarkShareEntry, expectedAccountId: String,
        onStep: suspend (String) -> Unit): SharedVideo =
        auth.useSession(accountProof = true) { session ->
            val owner = auth.account.value ?: throw DriveAuthRequired()
            if (session == null) throw DriveAuthRequired()
            check(owner.id == expectedAccountId) { "夸克账号已变化，请核对账号后重新选择" }
            check(entry.video) { "请选择视频文件" }
            val key = animeHash(listOf(owner.id, link.id, entry.id, entry.stamp, entry.size).joinToString("\u0000"))
            val record = copies.getString(key)
            val fid = when {
                record?.startsWith("file:") == true -> record.removePrefix("file:")
                record?.startsWith("task:") == true -> finishCopy(key, record.removePrefix("task:"), session, onStep)
                record == "submitting" -> error("上次转存结果未确认，请在夸克网盘的漫流文件夹中查看")
                else -> {
                    val share = shareToken(link, session)
                    val selected = directory(link, share, entry.parent, entry.page, session).entries
                        .singleOrNull { it.id == entry.id && it.video && it.name == entry.name &&
                            it.stamp == entry.stamp && it.size == entry.size }
                        ?: error("所选分享文件已变化，请返回目录重试")
                    val target = importFolder(session)
                    onStep("正在转存所选视频…")
                    val body = JSONObject().put("fid_list", JSONArray(listOf(entry.id)))
                        .put("fid_token_list", JSONArray(listOf(selected.shareKey))).put("to_pdir_fid", target)
                        .put("pwd_id", link.id).put("stoken", share).put("pdir_fid", "0")
                        .put("pdir_save_all", false).put("exclude_fids", JSONArray()).put("scene", "link")
                    currentCoroutineContext().ensureActive()
                    auth.requireCurrent(session)
                    rememberCopy(key, "submitting")
                    val saved = api("share/sharepage/save", session, body = body, base = QuarkShareApi)
                    // An explicit error can be retried. A lost acknowledgement cannot safely replay the write.
                    if (!saved.ok && (saved.code != Int.MIN_VALUE || saved.status == 401)) removeCopy(key)
                    val task = saved.requireSuccess().data?.optString("task_id")?.takeIf(fileIdPattern::matches)
                        ?: error("夸克未返回转存记录，请在网盘的漫流文件夹中查看")
                    rememberCopy(key, "task:$task")
                    finishCopy(key, task, session, onStep)
                }
            }
            onStep("正在获取视频…")
            val file = CloudFile(owner.id, "/$fid/${entry.name}", size = entry.size, version = key)
            val access = ticket(file, session)
            SharedVideo(access.url, entry.name, access.headers, file)
        }

    suspend fun open(file: CloudFile): MediaAccessSession = auth.useSession(accountProof = true) { session ->
        check(session != null && auth.account.value?.id == file.accountId) { "请登录原来的夸克账号后继续下载" }
        ticket(file, session)
    }

    private suspend fun shareToken(link: QuarkLink, session: QuarkWebSession?): String =
        api("share/sharepage/token", session, body = JSONObject().put("pwd_id", link.id).put("passcode", link.passcode)
            .put("support_visit_limit_private_share", true))
            .requireSuccess().data?.optString("stoken")?.takeIf { it.isNotBlank() } ?: error("夸克未返回分享目录")

    private suspend fun directory(link: QuarkLink, share: String, parent: String, page: Int,
        session: QuarkWebSession?,
    ): QuarkSharePage {
        val reply = api("share/sharepage/detail", session, mapOf("pwd_id" to link.id, "stoken" to share,
            "pdir_fid" to parent, "_page" to page.toString(), "_size" to PageSize.toString(),
            "_fetch_total" to "1", "_fetch_share" to "1", "force" to "0", "ver" to "2"))
            .requireSuccess()
        val rows = reply.data?.optJSONArray("list") ?: error("夸克未返回分享文件")
        val entries = (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("fid").takeIf(fileIdPattern::matches) ?: return@mapNotNull null
            val name = row.optString("file_name").takeIf { it.isNotBlank() && '/' !in it && '\\' !in it }
                ?: return@mapNotNull null
            val folder = row.optBoolean("dir", row.optInt("file_type", -1) == 0)
            val entry = QuarkShareEntry(id, parent, page, name, folder, row.optLong("size", -1).takeIf { it > 0 },
                row.optString("updated_at"), row.optString("share_fid_token"))
            entry.takeIf { it.directory || it.video && it.shareKey.isNotBlank() }
        }.distinctBy { it.id }
        val total = reply.json.optJSONObject("metadata")?.optInt("_total", -1) ?: -1
        val more = if (total >= 0) page.toLong() * PageSize < total else rows.length() >= PageSize
        return QuarkSharePage(entries, more)
    }

    private suspend fun importFolder(session: QuarkWebSession): String {
        val paths = JSONObject().put("file_path", JSONArray(listOf(ImportPath))).put("namespace", "0")
        val lookup = api("file/info/path_list", session, body = paths)
        if (lookup.needsLogin) throw DriveAuthRequired()
        val known = lookup.json.optJSONArray("data")?.optJSONObject(0)
        if (lookup.ok && known != null && known.optString("file_path") == ImportPath && known.optBoolean("dir", true)) {
            known.optString("fid").takeIf(fileIdPattern::matches)?.let { return it }
        }
        val body = JSONObject().put("pdir_fid", "0").put("file_name", "")
            .put("dir_path", ImportPath).put("dir_init_lock", false)
        return api("file", session, body = body).requireSuccess().data?.optString("fid")?.takeIf(fileIdPattern::matches)
            ?: error("夸克未返回漫流文件夹")
    }

    private suspend fun finishCopy(key: String, task: String, session: QuarkWebSession,
        onStep: suspend (String) -> Unit,
    ): String {
        check(task.matches(fileIdPattern)) { "夸克转存记录无效" }
        onStep("正在等待夸克转存…")
        repeat(25) { attempt ->
            if (attempt > 0) delay(1_200L)
            val result = api("task", session, mapOf("task_id" to task, "retry_index" to attempt.toString()))
                .requireSuccess().data ?: error("夸克未返回转存状态")
            when (result.optInt("status", -1)) {
                2 -> {
                    val ids = result.optJSONObject("save_as")?.optJSONArray("save_as_top_fids")
                    val fid = ids?.takeIf { it.length() == 1 }?.optString(0)?.takeIf(fileIdPattern::matches)
                        ?: error("夸克没有返回已转存文件，请在网盘的漫流文件夹中查看")
                    rememberCopy(key, "file:$fid")
                    return fid
                }
                3 -> {
                    removeCopy(key)
                    error("夸克转存失败，请重试")
                }
            }
        }
        error("夸克仍在转存，稍后再试即可继续")
    }

    private suspend fun ticket(file: CloudFile, session: QuarkWebSession): MediaAccessSession {
        val fid = file.path.removePrefix("/").substringBefore('/')
        check(file.isVideo && fid.matches(fileIdPattern)) { "夸克视频记录无效" }
        val reply = api("file/download", session, body = JSONObject().put("fids", JSONArray(listOf(fid))))
            .requireSuccess()
        val row = reply.json.optJSONArray("data")?.takeIf { it.length() == 1 }?.optJSONObject(0)
        check(row != null && row.optString("fid", fid) == fid &&
            (file.size == null || row.optLong("size", file.size) == file.size)) { "夸克未返回所选视频的原文件" }
        val address = animeMediaUrl(row.optString("download_url"))
        check(address.isHttps) { "夸克未返回可用的视频地址" }
        val headers = buildMap {
            put("Referer", "$QuarkWeb/")
            put("User-Agent", QuarkBrowserAgent)
            if (address.port == 443 && (address.host == "quark.cn" || address.host.endsWith(".quark.cn")) && session.authenticated) {
                put("Cookie", session.header)
            }
        }
        return MediaAccessSession(file, address.toString(), headers, seekable = true)
    }

    private suspend fun api(path: String, session: QuarkWebSession?, query: Map<String, String> = emptyMap(),
        body: JSONObject? = null, base: String = QuarkWebApi,
    ): QuarkWebReply {
        currentCoroutineContext().ensureActive()
        if (session != null) auth.requireCurrent(session)
        return auth.call("$base/$path", mapOf("pr" to "ucpro", "fr" to "pc", "uc_param_str" to "",
            "__t" to wallTimeMillis().toString()) + query, body, session)
    }

    private fun rememberCopy(key: String, value: String) {
        check(copies.edit().putString(key, value).commit()) { "无法保存本机的夸克转存记录" }
    }

    private fun removeCopy(key: String) {
        check(copies.edit().remove(key).commit()) { "无法更新本机的夸克转存记录" }
    }
}
