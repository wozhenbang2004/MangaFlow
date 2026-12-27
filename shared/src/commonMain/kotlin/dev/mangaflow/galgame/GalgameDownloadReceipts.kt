package dev.mangaflow.galgame

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.sha256

private const val INTERRUPTED = "galgame-interrupted/"
private val pendingId = Regex("galgame-interrupted/[0-9a-f]{64}")
private val runtimeId = Regex("android-gal-runtime/[a-z0-9-]{1,64}/[A-Za-z0-9.-]{1,64}")
private val pinned = galDirectCatalog.flatMap { it.directFiles }.associateBy(GalDirectDownload::key)

internal fun galPinnedDownload(key: String): GalDirectDownload? = pinned[key]

// Preserve a local receipt across restarts without saving website paths or signed URLs.
internal fun galWebReceiptKey(key: String): String = if (!key.startsWith("galgame-web/")) key
    else "galgame-site/" + sha256(key.encodeToByteArray()).galCloudHex()

internal fun galInterruptedKey(key: String): String = if (pendingId.matches(key)) key
    else INTERRUPTED + sha256(key.encodeToByteArray()).galCloudHex()

/** A chosen launch EXE can change within the same unpacked folder. Reusing a library id
 * for a different installation or replacing a package must not inherit a Play button. */
internal fun GalGame.galDownloadBinding(): String = sha256(listOf(
    id, addedAt.toString(), folderUri?.galFolderKey(), androidPackageName, androidSigningKey, androidVersionCode?.toString(),
).joinToString("") { if (it == null) "-1:" else "${it.length}:$it" }.encodeToByteArray()).galCloudHex()

internal fun GalOnlineGame.galReceiptJson(): JSONObject = JSONObject()
    .put("id", key).put("source", source.name).put("title", title.take(200))
    .put("page", pageUrl.substringBefore('?').substringBefore('#'))
    .put("vndb", vndbId).put("bangumi", bangumiId ?: 0)

internal fun JSONObject.galReceiptWork(): GalOnlineGame? {
    val source = GalSource.entries.firstOrNull { it.name == optString("source") } ?: return null
    val page = galProviderPage(source, optString("page")) ?: return null
    val id = optString("id").take(250).takeIf(String::isNotBlank) ?: return null
    val title = optString("title").take(200).takeIf(String::isNotBlank) ?: return null
    return GalOnlineGame(id, source, title, page, vndbId = normalizedGalVndbId(optString("vndb")),
        bangumiId = optInt("bangumi").takeIf { it > 0 })
}

/** Only a still-pinned public author release can be retried directly from the queue.
 * A resolver, a browser session or an updated build always requires a new selection. */
internal fun GalDownloadState.authorRetry(key: String): GalDirectDownload? {
    val owner = work ?: return null
    if (phase != GalDownloadPhase.FAILED || owner.source != GalSource.AUTHOR || requestedDigest == null) return null
    val current = galDirectCatalog.singleOrNull { it.stageId == owner.stageId && it.pageUrl == owner.pageUrl } ?: return null
    return current.directFiles.singleOrNull {
        it.key == key && it.platform == platform && it.sha256 == requestedDigest && it.webSession == null &&
            it.archivePassword == null && it.isUsable()
    }
}

/** The marker describes a user request, never a partial file. Only an atomic platform
 * publication followed by a complete receipt makes a package available for installation. */
internal fun encodeGalDownloadRequests(snapshot: Map<String, GalDownloadState>): String {
    val rows = JSONArray()
    for ((key, state) in snapshot) {
        if (state.file != null || state.cancelling) continue
        val platform = state.platform ?: continue
        val id = if (runtimeId.matches(key)) key else galInterruptedKey(key)
        val row = JSONObject().put("request", id).put("platform", platform.name)
        val owner = state.work
        if (owner != null && owner.source in setOf(GalSource.AUTHOR, GalSource.KUNGAL, GalSource.GALZY)) {
            row.put("work", owner.galReceiptJson())
            if (owner.source == GalSource.AUTHOR) row.put("digest", state.requestedDigest)
        }
        if (state.phase == GalDownloadPhase.FAILED && !state.interruptedAtRestart) {
            row.put("failed", true).put("received", state.received).put("total", state.total)
        }
        rows.put(row)
    }
    return rows.toString()
}

internal fun readGalDownloadRequests(raw: String?, completed: MutableMap<String, GalDownloadState>) {
    val rows = raw?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val id = row.optString("request")
        if (!pendingId.matches(id) && !runtimeId.matches(id)) continue
        val platform = GalDownloadPlatform.entries.firstOrNull { it.name == row.optString("platform") } ?: continue
        val owner = row.optJSONObject("work")?.galReceiptWork()
        val fixed = if (owner?.source == GalSource.AUTHOR) galDirectCatalog.firstOrNull {
            it.stageId == owner.stageId && it.pageUrl == owner.pageUrl
        }?.directFiles?.singleOrNull { it.platform == platform && galInterruptedKey(it.key) == id } else null
        val key = fixed?.key ?: id
        if (key in completed) continue
        val failed = row.optBoolean("failed")
        val progress = GalTransferProgress()
        if (failed) progress.report(row.optLong("received").coerceIn(0L, GAL_PACKAGE_LIMIT),
            row.optLong("total").takeIf { it in 1L..GAL_PACKAGE_LIMIT })
        completed[key] = GalDownloadState(GalDownloadPhase.FAILED, work = owner, platform = platform,
            label = fixed?.label ?: if (owner == null) "中断任务 · ${id.takeLast(6).uppercase()}" else null,
            message = if (failed) "上次下载未完成。" else "上次下载结果未确认，请先核对下载目录。重新下载将从头开始。",
            requestedDigest = row.optString("digest").takeIf(String::isNotEmpty),
            interruptedAtRestart = !failed, progress = progress)
    }
}
