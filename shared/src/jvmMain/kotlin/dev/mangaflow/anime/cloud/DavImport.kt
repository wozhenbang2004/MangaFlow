package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.Request
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.storage.preferences
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.security.MessageDigest
import java.util.Base64

/** Only a user-initiated upload holds the source URL. Recovery can check or finish that upload,
 * but it cannot fetch the source again. A partial PUT is never exposed as a playable episode. */
internal class DavImport(
    private val context: PlatformContext,
    private val account: CloudAccount,
    private val dav: DavRequest,
    private val address: (String, Boolean) -> HttpUrl,
    private val checkActive: () -> Unit,
    private val checkGrant: () -> Unit,
) {
    private val receipts by lazy { preferences(context, "anime_dav_imports") }
    private val folder = address(account.importDir, true)
    private val destination = animeHash(account.id + ":" + folder)
    private fun path(name: String) = account.importDir.trimEnd('/') + "/" + name
    private fun temp(task: RemoteImportTask) = "MangaFlow-${task.id}.part"
    private fun url(name: String) = address(path(name), false)
    private suspend fun find(name: String) = dav.inspectIfPresent(url(name), path(name))?.item

    private fun validate(task: RemoteImportTask) {
        require(task.accountId == account.id && task.directory == account.importDir &&
            task.directoryId == destination && task.id.matches(Regex("[a-fA-F0-9-]{36}")) &&
            task.fileName.none { it == '/' || it == '\\' } && CloudFile(account.id, task.fileName).isVideo &&
            task.size >= PROBE_SIZE && task.proof.isNotBlank()) { "请恢复转存时的网盘账号和目录" }
    }

    suspend fun preview(input: String): RemoteMedia = inspectVideoLink(dav.client, account, input)

    suspend fun prepare(media: RemoteMedia): RemoteImportTask {
        require(media.accountId == account.id && media.directory == account.importDir) { "转存目录已变更，请重新选择" }
        val checked = preview(media.url)
        require(checked.proof == media.proof && checked.host == media.host && checked.size == media.size &&
            checked.fileName == media.fileName) { "来源文件已改变，请重新确认" }
        val methods = dav.allowedMethods(folder)
        check("PUT" in methods && "MOVE" in methods) { "转存目录未声明 PUT 和 MOVE 权限" }
        val available = dav.inspect(folder, account.importDir).children.available
        check(available == null || available >= media.size) { "网盘剩余空间不足，请更换转存目录" }
        check(find(media.fileName) == null) { "目标已有同名文件，请直接选择或更换目录" }
        return RemoteImportTask(account.id, randomUuid(), account.importDir, media.fileName, media.size,
            destination, media.proof)
    }

    suspend fun upload(task: RemoteImportTask, media: RemoteMedia, progress: (Double) -> Unit) {
        validate(task)
        require(task.accountId == media.accountId && task.directory == media.directory &&
            task.fileName == media.fileName && task.size == media.size && task.proof == media.proof)
        val temporary = temp(task)
        val source = Request.Builder().url(media.url).header("Accept-Encoding", "identity")
            .header("User-Agent", OPEN_AGENT).header("Cache-Control", "no-store").get().build()
        val put = dav.request(url(temporary)).header("If-None-Match", "*")
            .header("Content-Type", "application/octet-stream").method("PUT", null).build()
        val digest = MessageDigest.getInstance("SHA-256")
        var bytes = 0L
        var lastUpdate = 0L
        val reply = try {
            checkGrant()
            dav.client.relayToPut(source, put, task.size, PROBE_SIZE, verifyPrefix = {
                check(videoFingerprint(it) == task.proof) { "直链内容已改变，请重新确认" }
            }) { buffer, count ->
                checkActive()
                digest.update(buffer, 0, count)
                bytes += count
                val now = monotonicTimeMillis()
                if (now - lastUpdate >= 350L && bytes < task.size) {
                    lastUpdate = now
                    progress(bytes.toDouble() / task.size * 100.0)
                }
            }
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            if (failure is DriveAuthRequired) throw failure
            throw RemoteImportRejected("传输中断，请核对 $temporary 后重试")
        }
        if (reply.code != 201 || bytes != task.size) {
            val reason = when (reply.code) {
                401, 403 -> "请重新授权写入"
                507 -> "网盘空间不足"
                412 -> "临时文件已存在"
                else -> "网盘未签收完整文件（${reply.code}）"
            }
            throw RemoteImportRejected("$reason，请核对 $temporary 后重试")
        }
        checkActive()
        val record = JSONObject().put("sha256", Base64.getEncoder().encodeToString(digest.digest()))
            .put("tag", reply.header("ETag"))
        check(receipts.edit().putString(task.id, record.toString()).commit()) { "未能保存上传凭据，请核对 $temporary" }
    }

    // Verify by reading the authorized representation, never by matching a file name alone.
    private suspend fun verify(file: CloudFile, task: RemoteImportTask, expected: String) {
        check(!file.directory && file.size == task.size) { "网盘返回的文件长度不符，请核对目录" }
        val target = url(file.name)
        val range = dav.request(target).header("Range", "bytes=0-${PROBE_SIZE - 1}").get().build()
        val reply = dav.client.readPrefix(range, PROBE_SIZE, 15_000L) { it.code == 200 || it.code == 206 }
            ?: error("暂时无法读取转存文件，请稍后核对")
        val extension = task.fileName.substringAfterLast('.').lowercase()
        val (size, proof) = when (reply.code) {
            200, 206 -> {
                val hash = reply.header("Repr-Digest")?.split(',')?.map { it.trim() }
                    ?.singleOrNull { it.startsWith("sha-256=:") }?.substringAfter('=')?.removeSurrounding(":")
                check(hash == null || hash == expected) { "网盘文件摘要不符，请手动核对" }
                reply.videoSample(extension)
            }
            301, 302, 303, 307, 308 -> {
                val next = reply.header("Location")?.let(target::resolve)
                check(next != null && next.isHttps) { "网盘原文件地址无效，请重新授权" }
                // A redirect is a fresh, anonymous media request, even for a same-host CDN.
                dav.client.videoSample(animeMediaUrl(next.toString()).toString().toHttpUrl(), extension, followCdn = true)
            }
            else -> dav.fail(reply.code)
        }
        check(task.size == size && task.proof == proof) { "视频内容与确认时不一致，请核对目录" }
    }

    private fun rejected(task: RemoteImportTask, reason: String): Nothing {
        receipts.edit().remove(task.id).apply()
        throw RemoteImportRejected("$reason，请核对 ${temp(task)} 后重试")
    }

    suspend fun finish(task: RemoteImportTask): RemoteImportProgress {
        validate(task)
        val temporary = temp(task)
        val record = receipts.getString(task.id)?.let { JSONObject(it) }
        val staging = find(temporary)
        val existing = find(task.fileName)
        if (record == null) {
            if (existing == null) rejected(task, "上次上传未完成")
            error("网盘已有同名文件，缺少上传回执，请手动核对")
        }
        val digest = record.getString("sha256")
        if (staging != null) {
            if (existing != null) rejected(task, "目标已有同名文件，未覆盖")
            val tag = staging.version
            val strong = tag.length >= 3 && tag.first() == '"' && tag.last() == '"' &&
                tag.substring(1, tag.lastIndex).all { it.code == 0x21 || it.code in 0x23..0x7e }
            if (staging.directory || staging.size != task.size || !strong ||
                record.optString("tag").let { it.isNotBlank() && it != tag }) {
                rejected(task, "无法确认临时文件版本或长度")
            }
            verify(staging, task, digest)
            checkGrant()
            val move = dav.request(url(temporary)).header("Destination", url(task.fileName).toString())
                .header("If-Match", tag).header("Overwrite", "F").method("MOVE", null).build()
            val result = dav.send(move)
            if (result.code == 412) rejected(task, "文件版本变化或目标已存在")
            if (result.code != 201) dav.fail(result.code)
        } else {
            if (existing == null) rejected(task, "转存目录中已找不到上传的视频")
            // A lost MOVE response cannot be reconstructed from a destination name, length
            // or ETag (ETags are URI-local). Require a representation digest for this case.
            check((existing.version.isNotBlank() && existing.key == record.optString("target")) ||
                dav.digests(url(task.fileName), existing)["sha-256"] == digest) {
                "转存结果缺少可核对的完整摘要，请从目标目录手动选择"
            }
        }
        val saved = existing ?: find(task.fileName) ?: return RemoteImportProgress(null)
        if (existing == null && saved.version.isNotBlank()) {
            receipts.edit().putString(task.id, record.put("target", saved.key).toString()).apply()
        }
        verify(saved, task, digest)
        return RemoteImportProgress(100.0, saved)
    }
}
